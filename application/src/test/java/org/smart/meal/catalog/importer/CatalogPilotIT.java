package org.smart.meal.catalog.importer;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.catalog.domain.RawRecipe;
import org.smart.meal.catalog.domain.RawRecipeRepository;
import org.smart.meal.catalog.domain.RecipeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.smart.meal.catalog.RecipeSource.EDA_RU;

@SpringBootTest(properties = {"smartmeal.catalog.import.max-pages=2", "smartmeal.catalog.import.request-interval=0s"})
@Import({TestcontainersConfiguration.class, CatalogPilotIT.Stubs.class})
class CatalogPilotIT {
    private static final String EDA = "https://eda.rambler.ru/recepty/supy/";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private CatalogImportProperties properties;
    @Autowired private CatalogImportRunner runner;
    @Autowired private StubHttp http;
    @Autowired private RawRecipeRepository raw;
    @Autowired private RecipeRepository recipes;
    @Autowired private RawRecipeImporter importer;
    @Autowired private JsonLdRecipeExtractor extractor;
    @Autowired private SitemapReader sitemaps;
    @Autowired private SourceHttpClient client;

    @Test
    void resumesPendingPagesAndCountsOnlySuccessfulRecipes() throws IOException {
        RawRecipe pending = new RawRecipe(EDA_RU, EDA + "pending-1");
        pending.assignPilot(properties.pilotId());
        pending.fetched(200, extractor.extract(JsonLdRecipeParsingTest.fixture("eda/omelet.html"))
                .orElseThrow().toString());
        raw.save(pending);
        runner.run(ImportStage.PILOT);
        assertThat(raw.countBySourceAndPilotIdAndRecipeIdIsNotNull(EDA_RU, "pilot-1")).isEqualTo(2);
        assertThat(recipes.findBySourceUrl(EDA + "pending-1")).isPresent();
        assertThat(recipes.findBySourceUrl(EDA + "valid-3")).isPresent();
        assertThat(raw.findByUrl(EDA + "empty-2").orElseThrow().getStatus()).isEqualTo(RawRecipe.Status.NO_RECIPE);
        assertThat(runner.getExitCode()).isZero();
        assertThat(http.requests).doesNotContain(EDA + "pending-1", EDA + "unused-4");
        // A later failed REPARSE must not expand an already completed batch.
        RawRecipe previous = raw.findByUrl(EDA + "valid-3").orElseThrow();
        previous.parseFailed("reparse failed");
        raw.save(previous);
        int before = http.requests.size();
        runner.run(ImportStage.PILOT);
        assertThat(http.requests).hasSize(before);
    }

    @Test
    void accessDenialStopsTheSourceAndKeepsTheStatus() {
        // A separate crawler keeps the runner's stopped sources clean for the other tests.
        var denied = new CatalogImportProperties(List.of(), List.of(EDA_RU), 2, "denied", null,
                properties.requestDelay(), properties.retry(), properties.timeout(), properties.userAgent(),
                0, properties.images(), properties.reportDir());
        var crawler = new RecipeCrawler(sitemaps, client, extractor, raw, recipes, importer, denied);
        http.sitemap = List.of(EDA + "denied-8", EDA + "after-9");
        try {
            assertThatThrownBy(() -> crawler.crawl(new EdaRuParser(), true))
                    .isInstanceOf(SourceStoppedException.class).hasMessageContaining("403");
        } finally {
            http.sitemap = DEFAULT_SITEMAP;
        }
        assertThat(raw.findByUrl(EDA + "denied-8").orElseThrow().getHttpStatus()).isEqualTo(403);
        assertThat(http.requests).contains(EDA + "denied-8").doesNotContain(EDA + "after-9");
    }

    @Test
    void cooldownSurvivesProcessRestartAndCoversImages() throws IOException {
        var clock = Clock.fixed(Instant.parse("2026-01-01T10:00:00Z"), ZoneOffset.UTC);
        SourceHttpClient first = new SourceHttpClient(
                uri -> new HttpFetcher.Response(429, new byte[0], null, "120", null),
                properties, jdbc, clock, duration -> { throw new SimulatedShutdown(); });
        assertThatThrownBy(() -> first.fetch(EDA_RU, URI.create(EDA + "first-5")))
                .isInstanceOf(SimulatedShutdown.class);
        List<Duration> waits = new ArrayList<>();
        SourceHttpClient restarted = new SourceHttpClient(uri -> new HttpFetcher.Response(200, new byte[0], null),
                properties, jdbc, clock, waits::add);
        restarted.fetch(EDA_RU, URI.create("https://img02.rl0.ru/main.jpg"));
        assertThat(waits).containsExactly(Duration.ofSeconds(120));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog_source_pause", Integer.class)).isZero();
    }

    static class SimulatedShutdown extends RuntimeException {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {
        @Bean
        @Primary
        StubHttp stubHttp() {
            return new StubHttp();
        }
    }

    private static final List<String> DEFAULT_SITEMAP = List.of(EDA + "pending-1", EDA + "empty-2",
            EDA + "valid-3", EDA + "unused-4");

    static class StubHttp implements HttpFetcher {
        final ConcurrentLinkedQueue<String> requests = new ConcurrentLinkedQueue<>();
        volatile List<String> sitemap = DEFAULT_SITEMAP;

        @Override
        public Response fetch(URI uri) throws IOException {
            requests.add(uri.toString());
            String page = switch (uri.getPath()) {
                case "/sitemap-index.xml" -> urls(sitemap);
                case "/recepty/supy/empty-2" -> "<html></html>";
                case "/recepty/supy/valid-3" -> JsonLdRecipeParsingTest.fixture("eda/omelet.html");
                default -> null;
            };
            return page == null ? new Response(403, new byte[0], null)
                    : new Response(200, page.getBytes(StandardCharsets.UTF_8), "text/html");
        }

        private String urls(List<String> urls) {
            return "<urlset><url><loc>" + String.join("</loc></url><url><loc>", urls) + "</loc></url></urlset>";
        }
    }
}
