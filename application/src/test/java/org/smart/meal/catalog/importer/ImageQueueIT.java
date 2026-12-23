package org.smart.meal.catalog.importer;

import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.smart.meal.catalog.importer.ImageQueue.Batch;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.smart.meal.catalog.RecipeSource.EDA_RU;

class ImageQueueIT {
    private static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:17");
    private static JdbcTemplate jdbc;
    private static ImageQueue queue;
    private static byte[] jpeg;

    @TempDir Path root;
    private final List<String> requests = new ArrayList<>();
    private final CatalogImportProperties properties = new CatalogImportProperties(List.of(), List.of(EDA_RU),
            1, "test", Duration.ZERO, null, new CatalogImportProperties.Retry(1, Duration.ofMinutes(15)),
            Duration.ofSeconds(5), "test", 500, new CatalogImportProperties.Images(true, false), Path.of("reports"));

    @BeforeAll
    static void start() throws IOException {
        DATABASE.start();
        var ds = new DriverManagerDataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
        jdbc = new JdbcTemplate(ds);
        queue = new ImageQueue(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)));
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB), "jpeg", output);
        jpeg = output.toByteArray();
    }

    @AfterAll
    static void stop() {
        DATABASE.stop();
    }

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE recipe, catalog_image_run, catalog_image_cleanup, catalog_source_pause CASCADE");
        jdbc.update("INSERT INTO catalog_image_run(source, state) VALUES ('EDA_RU','RUNNING')");
    }

    private void recipe(String code, String url, String path) {
        jdbc.update("""
                INSERT INTO recipe(id, code, servings, source, source_url, source_locale,
                                   status, created_at, updated_at, source_image_url, image_path)
                VALUES (gen_random_uuid(), ?, 1, 'EDA_RU', ?, 'ru', 'ACTIVE', clock_timestamp(), now(), ?, ?)
                """, code, "https://eda.ru/" + code, url, path);
    }

    private RecipeImageDownloader worker(Batch batch, URI media) {
        var client = new SourceHttpClient(uri -> {
            requests.add(uri.toString());
            return switch (uri.getPath()) {
                case "/bad" -> new HttpFetcher.Response(200, "<html>".getBytes(), "image/jpeg");
                case "/busy" -> new HttpFetcher.Response(503, new byte[0], null);
                case "/blocked" -> new HttpFetcher.Response(403, new byte[0], null);
                case "/pause" -> new HttpFetcher.Response(429, new byte[0], null, "600", null);
                default -> new HttpFetcher.Response(200, jpeg, "image/jpeg");
            };
        }, properties, jdbc);
        return new RecipeImageDownloader(queue, client, new ImageStorageProperties(root), properties, batch, media);
    }

    private String path(String code) {
        return jdbc.queryForObject("SELECT image_path FROM recipe WHERE code=?", String.class, code);
    }

    private String status(String code) {
        return jdbc.queryForObject("SELECT status FROM monitoring.image_jobs WHERE code=?", String.class, code);
    }

    @Test
    void verifiesBeforeCommitResumesAndCleansOnlyAfterLastReference() throws Exception {
        String original = "recipes/test/main.jpg";
        Files.createDirectories(root.resolve("recipes/test"));
        Files.write(root.resolve(original), jpeg);
        recipe("test", "https://img02.rl0.ru/test", original);
        jdbc.update("""
                INSERT INTO recipe_step(id,recipe_id,number,image_path)
                SELECT gen_random_uuid(),id,1,? FROM recipe
                """, original);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        try {
            var media = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/media/");
            assertThatThrownBy(() -> worker(Batch.LOCAL, media).downloadMissing(EDA_RU, 1))
                    .isInstanceOf(IOException.class).hasMessageContaining("Media check failed");
            assertThat(path("test")).isEqualTo(original);
            assertThat(root.resolve(original)).exists();
            assertThat(status("test")).isEqualTo("PROCESSING");
            serveMedia(server);
            worker(Batch.LOCAL, media).downloadMissing(EDA_RU, 1);
            assertThat(status("test")).isEqualTo("COMPLETED");
            assertThat(root.resolve(original)).exists();
            assertThat(path("test")).endsWith(".webp");
            assertThat(WebpCodec.verify(Files.readAllBytes(root.resolve(path("test")))))
                    .isEqualTo(new WebpCodec.Size(32, 24));
            jdbc.update("DELETE FROM recipe_step");
            worker(Batch.LOCAL, media).downloadMissing(EDA_RU, 1);
            assertThat(root.resolve(original)).doesNotExist();
            assertThat(requests).isEmpty();
        } finally {
            server.stop(0);
        }
    }

    private void serveMedia(HttpServer server) {
        server.createContext("/media/", exchange -> {
            byte[] data = Files.readAllBytes(root.resolve(exchange.getRequestURI().getPath().substring(7)));
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
    }

    @Test
    void pilotChecksOneHundredDistinctDownloadsAndLeavesTheRestForBulk() throws Exception {
        for (int i = 0; i < 101; i++) {
            recipe("pilot_" + i, "https://img02.rl0.ru/" + i, null);
        }
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serveMedia(server);
        server.start();
        try {
            var media = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/media/");
            worker(Batch.PILOT, media).downloadMissing(EDA_RU, 100);
            assertThat(requests).hasSize(100).doesNotHaveDuplicates();
            assertThat(jdbc.queryForObject("SELECT checked=100 AND pending=1 AND ready=100 FROM monitoring.image_progress",
                    Boolean.class)).isTrue();
            worker(Batch.BULK, null).downloadMissing(EDA_RU, 500);
            assertThat(requests).hasSize(101).doesNotHaveDuplicates();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM recipe WHERE image_path LIKE '%.webp'",
                    Integer.class)).isEqualTo(101);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void skipsPlaceholdersReusesUrlsAndHonoursChanges() throws Exception {
        String url = "https://img02.rl0.ru/photo";
        recipe("empty", null, null);
        recipe("placeholder", "https://img02.rl0.ru/no_img.jpg?x=1", null);
        recipe("one", url, null);
        recipe("two", url, null);
        var worker = worker(Batch.DEFAULT, null);
        worker.downloadMissing(EDA_RU, 1);
        assertThat(status("empty")).isEqualTo("NO_SOURCE");
        assertThat(status("placeholder")).isEqualTo("NO_SOURCE");
        assertThat(status("two")).isEqualTo("PENDING");
        worker.downloadMissing(EDA_RU, 10);
        assertThat(requests).containsExactly(url);
        assertThat(path("two")).isNotEqualTo(path("one"));
        assertThat(root.resolve(path("one"))).hasSameBinaryContentAs(root.resolve(path("two")));
        String old = path("one");
        jdbc.update("UPDATE recipe SET image_path=NULL, source_image_url=? WHERE code='one'", url + "2");
        worker.downloadMissing(EDA_RU, 10);
        assertThat(requests).containsExactly(url, url + "2");
        assertThat(path("one")).isNotEqualTo(old);
        assertThat(root.resolve(path("two"))).exists();
    }

    @Test
    void doesNotStarveLaterRowsOrLoopOverFailures() throws Exception {
        recipe("broken", "https://img02.rl0.ru/bad", null);
        recipe("busy", "https://img02.rl0.ru/busy", null);
        recipe("valid", "https://img02.rl0.ru/good", null);
        var worker = worker(Batch.BULK, null);
        worker.downloadMissing(EDA_RU, 2);
        assertThat(status("broken")).isEqualTo("FAILED");
        assertThat(status("busy")).isEqualTo("RETRY");
        worker.downloadMissing(EDA_RU, 2);
        assertThat(status("valid")).isEqualTo("COMPLETED");
        for (int i = 0; i < 4; i++) {
            jdbc.update("UPDATE catalog_image_job SET retry_at=now() WHERE status='RETRY'");
            worker.downloadMissing(EDA_RU, 2);
        }
        assertThat(status("busy")).isEqualTo("FAILED");
        assertThat(requests).hasSize(5);
        try (var files = Files.walk(root)) {
            assertThat(files.filter(Files::isRegularFile)).containsExactly(root.resolve(path("valid")));
        }
    }

    @Test
    void yieldsOnThrottleAndPersistsAccessDenial() {
        recipe("first", "https://img02.rl0.ru/pause", null);
        recipe("next", "https://img02.rl0.ru/other", null);
        for (int i = 1; i <= 3; i++) {
            jdbc.update("UPDATE catalog_source_pause SET retry_at=now()");
            assertThatThrownBy(() -> worker(Batch.BULK, null).downloadMissing(EDA_RU, 2))
                    .isInstanceOf(SourceStoppedException.class);
            assertThat(jdbc.queryForObject("SELECT state FROM catalog_image_run", String.class))
                    .isEqualTo(i < 3 ? "WAITING" : "BLOCKED");
            assertThat(status("first")).isEqualTo("PENDING");
        }
        jdbc.update("DELETE FROM catalog_source_pause");
        jdbc.update("UPDATE catalog_image_run SET state='RUNNING'");
        jdbc.update("UPDATE recipe SET source_image_url='https://img02.rl0.ru/blocked' WHERE code='first'");
        assertThatThrownBy(() -> worker(Batch.BULK, null).downloadMissing(EDA_RU, 2))
                .isInstanceOf(SourceStoppedException.class);
        assertThat(jdbc.queryForObject("SELECT state FROM catalog_image_run", String.class)).isEqualTo("BLOCKED");
        assertThat(requests).hasSize(4).doesNotContain("https://img02.rl0.ru/other");
    }

    @Test
    void rejectsTruncatedWebpAndBoundsChunkedHttp() throws Exception {
        byte[] webp = WebpCodec.convert(jpeg).bytes();
        assertThat(WebpCodec.convert(webp).bytes()).isSameAs(webp);
        assertThatThrownBy(() -> WebpCodec.convert(Arrays.copyOf(webp, webp.length - 1)))
                .isInstanceOf(IOException.class);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(jpeg);
            exchange.close();
        });
        server.start();
        try {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort())).build();
            assertThatThrownBy(() -> HttpClient.newHttpClient().send(request, JdkHttpFetcher.boundedBody(64)))
                    .isInstanceOf(IOException.class).hasMessageContaining("exceeds");
        } finally {
            server.stop(0);
        }
    }
}
