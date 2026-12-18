package org.smart.meal.pricing.scraper;

import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.sync.WoltWindow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "smartmeal.pricing.wolt-scheduling-enabled=true")
@Import(TestcontainersConfiguration.class)
class WoltSchedulingTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Night {
        @Bean
        @Primary
        Clock nightClock() {
            return Clock.fixed(WoltWindow.MAIN.start(LocalDate.of(2026, 10, 25)).plusSeconds(3600), ZoneOffset.UTC);
        }

        @Bean
        @Primary
        WoltHttpClient offlineClient() throws IOException {
            var http = mock(WoltHttpClient.class);
            String first = new ClassPathResource("pricing/wolt/fruits-1.json").getContentAsString(StandardCharsets.UTF_8);
            String last = new ClassPathResource("pricing/wolt/fruits-2.json").getContentAsString(StandardCharsets.UTF_8);
            when(http.get(any(), any(), any())).thenAnswer(call -> {
                URI uri = call.getArgument(0);
                if (uri.getHost().equals("wolt.com")) {
                    String slug = uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1);
                    return """
                            <script class="query-state" type="application/json">{"queries":[
                            {"queryKey":["venue","static","%s"],"state":{"data":{
                               "venue":{"currency":"EUR"},"order_minimum":400}}},
                            {"queryKey":["venue-assortment","category-listing","%s"],"state":{"data":{
                               "categories":[{"id":"ff40b3fe5f932d375a188380","slug":"fruits-10",
                                              "name":"Fruits","subcategories":[]}]}}}]}</script>
                            """.formatted(slug, slug);
                }
                assertThat(uri.getPath()).endsWith("/assortment/categories/slug/fruits-10");
                return uri.getRawQuery().contains("page_token=") ? last : first;
            });
            return http;
        }
    }

    @Test
    void startupInsideTheMainWindowImportsAllPilotVenuesIndependently(@Autowired JdbcTemplate jdbc) throws IOException {
        await().atMost(15, TimeUnit.SECONDS).untilAsserted(() -> assertThat(jdbc.queryForList("""
                SELECT store FROM monitoring.runs
                WHERE wolt_night = DATE '2026-10-25' AND wolt_attempt = 1 AND wolt_window = 'MAIN'
                  AND trigger_type = 'WOLT_NIGHT' AND source = 'WOLT' AND status = 'SUCCESS'
                  AND categories_pending = 0 AND pages = 2 AND duplicates = 1
                  AND items_found = 3 AND new_products = 3 AND catalog_size = 3 AND unavailable = 1""", String.class))
                .hasSize(12).doesNotHaveDuplicates().doesNotContain("METRO"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM wolt_queue", Integer.class)).isEqualTo(12);
        assertThat(jdbc.queryForObject("""
                SELECT count(DISTINCT s.id) FROM store_product p JOIN store s ON p.store_id = s.id
                WHERE p.external_id = 'eb671ad2d3611eda2ded17e8' AND p.available AND p.regular_price = 2.65
                  AND p.url = s.base_url || '/item-itemid-' || p.external_id""", Integer.class)).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM price_history", Integer.class)).isEqualTo(36);

        String report = new ClassPathResource("db/maintenance/wolt_pilot.sql").getContentAsString(StandardCharsets.UTF_8);
        var results = jdbc.queryForList(report);
        assertThat(results).hasSize(13).filteredOn(row -> !"METRO".equals(row.get("code")))
                .hasSize(12).allSatisfy(row -> assertThat(row)
                        .containsEntry("verification", "PENDING_SUMMARY")
                        .containsEntry("available", 2L).containsEntry("mismatches", 0L));
    }
}
