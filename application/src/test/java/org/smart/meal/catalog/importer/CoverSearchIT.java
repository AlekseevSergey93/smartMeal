package org.smart.meal.catalog.importer;

import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.smart.meal.catalog.importer.CoverSources.Photo;
import static org.smart.meal.catalog.importer.CoverVision.*;

class CoverSearchIT {
    private static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:17");
    private static SingleConnectionDataSource connection;
    private static JdbcTemplate db;
    private static byte[] jpeg;

    @TempDir Path root;
    private Photo current;
    private Verdict verdict = new Verdict("match","ok");
    private int downloads;
    private boolean mediaDown;
    private boolean sourceChanged;
    private boolean invalid;
    private boolean noMatch;
    private int generatedQueries;

    @BeforeAll
    static void start() throws Exception {
        DATABASE.start();
        connection = new SingleConnectionDataSource(DATABASE.getJdbcUrl(),DATABASE.getUsername(),DATABASE.getPassword(),true);
        Flyway.configure().dataSource(connection).load().migrate();
        db = new JdbcTemplate(connection);
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(800,600,BufferedImage.TYPE_INT_RGB),"jpeg",out);
        jpeg = out.toByteArray();
    }

    @AfterAll
    static void stop() {
        if (connection!=null) connection.destroy();
        DATABASE.stop();
    }

    @BeforeEach
    void reset() {
        db.execute("TRUNCATE recipe, catalog_cover_limit CASCADE");
        current = new Photo("Commons","File:Mango lassi.jpg","https://commons.wikimedia.org/wiki/File:Mango_lassi.jpg",
                "Photographer","CC BY 4.0","https://creativecommons.org/licenses/by/4.0/",CoverStorage.identity(jpeg),
                "https://upload.wikimedia.org/wikipedia/commons/f/ff/Mango.jpg",
                "https://thumb.wikimedia.org/wikipedia/commons/thumb/f/ff/Mango.jpg/330px-Mango.jpg","Mango lassi");
    }

    private UUID recipe(String code, String url, String path) {
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO recipe(id, code, servings, source, source_url, source_locale,
                                   status, created_at, updated_at, source_image_url, image_path)
                VALUES (?,?,1,'EDA_RU',?,'ru','ACTIVE',clock_timestamp(),now(),?,?)
                """,id,code,"https://eda.ru/"+code,url,path);
        db.update("INSERT INTO recipe_i18n VALUES (?,'ru','Манговый ласси',NULL)",id);
        db.update("INSERT INTO recipe_ingredient(recipe_id,position,name,original_text) VALUES (?,0,'Манго','Манго')",id);
        UUID step = UUID.randomUUID();
        db.update("INSERT INTO recipe_step(id,recipe_id,number) VALUES (?,?,1)",step,id);
        db.update("INSERT INTO recipe_step_i18n VALUES (?,'ru','Перемешать')",step);
        return id;
    }

    private void run() throws IOException {
        run(10);
    }

    private void run(int limit) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/media/commons/", exchange -> {
            try (exchange) {
                var file = root.resolve(Path.of(exchange.getRequestURI().getPath()).getFileName());
                byte[] bytes = Files.readAllBytes(file);
                exchange.sendResponseHeaders(mediaDown ? 503 : 200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var requests = new CoverRequests(db) {
                @Override byte[] image(String url, int limit) {
                    if (url.contains("/thumb/")) return jpeg;
                    downloads++;
                    if (sourceChanged) db.update("UPDATE recipe SET image_path='native.webp'");
                    return invalid ? new byte[]{1,2,3} : jpeg;
                }
            };
            var sources = new CoverSources(requests) {
                @Override List<Photo> find(String title, Terms terms) {
                    return noMatch ? List.of() : List.of(current);
                }
                @Override Photo refresh(Photo selected) { return current; }
            };
            var vision = new CoverVision(null) {
                @Override Terms terms(CoverSearch.Recipe r) {
                    generatedQueries++;
                    return new Terms("Lassi","mango lassi");
                }
                @Override Verdict check(CoverSearch.Recipe r, Photo p, byte[] bytes) { return verdict; }
            };
            var storage = new CoverStorage(root, URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/media/"),requests);
            new CoverSearch(db,sources,requests,vision,storage).run(limit);
        } finally {
            server.stop(0);
        }
    }

    private String state(UUID id) {
        return db.queryForObject("SELECT state FROM catalog_cover_search WHERE recipe_id=?",String.class,id);
    }

    @Test
    void interleavesDueRetriesWithNewRecipesAndReusesTheirQueries() throws Exception {
        noMatch=true;
        UUID first=recipe("a",null,null);
        UUID second=recipe("b",null,null);
        UUID future=recipe("c",null,null);
        run();
        assertThat(generatedQueries).isEqualTo(3);
        db.update("UPDATE catalog_cover_search SET state='RETRY',retry_at=now()-interval '2 minutes'");
        db.update("UPDATE catalog_cover_search SET retry_at=now()-interval '1 minute' WHERE recipe_id=?", second);
        db.update("UPDATE catalog_cover_search SET retry_at=now()+interval '1 hour' WHERE recipe_id=?", future);
        for (int i=0;i<10;i++) recipe("new"+i,null,null);
        run(4);
        assertThat(state(first)).isEqualTo("NO_MATCH");
        assertThat(state(second)).isEqualTo("RETRY");
        assertThat(generatedQueries).isEqualTo(6);
        db.update("UPDATE recipe_i18n SET title='Другой рецепт' WHERE recipe_id=?",second);
        run(1);
        assertThat(state(second)).isEqualTo("NO_MATCH");
        assertThat(generatedQueries).isEqualTo(7);
        assertThat(state(future)).isEqualTo("RETRY");
    }

    @Test
    void honoursSearchCooldownAndRecoversAfterTemporaryFailure() throws Exception {
        UUID id=recipe("a",null,null);
        noMatch=true;
        new CoverRequests(db).pause("cirrus","cirrussearch-too-busy-error",120);
        run();
        assertThat(state(id)).isEqualTo("RETRY");
        run();
        assertThat(db.queryForObject("SELECT attempts FROM catalog_cover_search",Integer.class)).isOne();
        db.update("UPDATE catalog_cover_search SET retry_at=now()");
        db.update("UPDATE catalog_cover_limit SET resume_at=now()");
        noMatch=false;
        run();
        assertThat(state(id)).isEqualTo("COMPLETED");
        assertThat(generatedQueries).isOne();
    }

    @Test
    void usesOnlyVisibleUnlinkedRecipesAndCannotPublishTheSameFileTwice() throws Exception {
        UUID first=recipe("a",null,null);
        recipe("linked","https://example.org/a.jpg",null);
        recipe("on_disk",null,"saved.webp");
        UUID hidden=recipe("hidden",null,null);
        db.update("UPDATE recipe SET status='HIDDEN' WHERE id=?",hidden);
        UUID duplicate=recipe("dup",null,null);
        db.update("UPDATE recipe SET duplicate_of=? WHERE id=?",first,duplicate);
        run();
        run();
        assertThat(db.queryForObject("SELECT count(*) FROM catalog_cover_search",Integer.class)).isEqualTo(1);
        assertThat(state(first)).isEqualTo("COMPLETED");
        assertThat(downloads).isOne();
        assertThat(db.queryForObject("SELECT author FROM monitoring.cover_search",String.class)).isEqualTo("Photographer");
        assertThat(db.queryForObject("SELECT count(image_path) FROM recipe",Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM catalog_image_job",Integer.class)).isZero();
        try (var files=Files.list(root)) {
            var names=files.toList();
            assertThat(names).hasSize(1);
            assertThat(names.getFirst().toString()).endsWith(".webp");
            assertThat(WebpCodec.verify(Files.readAllBytes(names.getFirst()))).isEqualTo(new WebpCodec.Size(800,600));
        }
        UUID second=recipe("b",null,null);
        run();
        assertThat(state(second)).isEqualTo("NO_MATCH");
        assertThat(downloads).isOne();
    }

    @Test
    void checksManualApprovalsAndWillNotUseChangedAttribution() throws Exception {
        UUID id=recipe("a",null,null);
        verdict=new Verdict("review","not sure");
        run();
        assertThat(state(id)).isEqualTo("REVIEW");
        assertThat(downloads).isZero();
        db.update("UPDATE catalog_cover_search SET state='APPROVED',reviewed=true");
        current=new Photo(current.provider(),current.title(),current.page(),"Different",current.license(),
                current.licenseUrl(),current.sha1(),current.url(),current.thumb(),current.description());
        run();
        assertThat(state(id)).isEqualTo("FAILED");
        assertThat(downloads).isZero();
    }

    @Test
    void recoveryAfterRenameVerifiesThroughMediaAndDoesNotDownloadTwice() throws Exception {
        UUID id=recipe("a",null,null);
        mediaDown=true;
        run();
        assertThat(state(id)).isEqualTo("RETRY");
        assertThat(db.queryForObject("SELECT image_path FROM catalog_cover_search",String.class)).isNull();
        db.update("UPDATE catalog_cover_search SET state='PROCESSING'");
        mediaDown=false;
        run();
        assertThat(state(id)).isEqualTo("COMPLETED");
        assertThat(downloads).isOne();
    }

    @Test
    void skipsARecipeChangedDuringPublication() throws Exception {
        UUID id=recipe("a",null,null);
        sourceChanged=true;
        run();
        assertThat(state(id)).isEqualTo("SKIPPED");
        assertThat(db.queryForObject("SELECT image_path FROM recipe",String.class)).isEqualTo("native.webp");
    }

    @Test
    void handlesMissingPhotosCorruptInputAndCooldown() throws Exception {
        UUID id=recipe("a",null,null);
        new CoverRequests(db).pause("wikimedia","429",120);
        run();
        assertThat(state(id)).isEqualTo("PENDING");
        db.execute("TRUNCATE catalog_cover_limit");
        noMatch=true;
        run();
        assertThat(state(id)).isEqualTo("NO_MATCH");
        noMatch=false;
        invalid=true;
        UUID bad=recipe("b",null,null);
        run();
        assertThat(state(bad)).isEqualTo("NO_MATCH");
        assertThat(root).isEmptyDirectory();
    }
}
