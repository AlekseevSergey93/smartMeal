package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackUnit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WoltScraperTest {

    private static final String HOME = """
            <script class="query-state" type="application/json">{"queries":[
              {"queryKey":["venue","static","test"],"state":{"data":{"venue":{"currency":"EUR"},"order_minimum":900}}},
              {"queryKey":["venue-assortment","category-listing","test"],"state":{"data":{"categories":[
                {"id":"a","slug":"food","name":"Food","subcategories":[
                  {"id":"b","slug":"fresh","name":"Fresh","subcategories":[
                    {"id":"c","slug":"fruit","name":"Fruit","subcategories":[]}]},
                  {"id":"d","slug":"beer","name":"Beer","subcategories":[
                    {"id":"e","slug":"lager","name":"Lager","subcategories":[]}]}]}
              ]}}}]}</script>
            """;
    private final ObjectMapper json = new ObjectMapper();
    private final ProductImportFilter filter = new ProductImportFilter(null, null, List.of("Food / Beer"), null, null);

    @Test
    void skipsNonFoodByNameBeforeParsingPricesAndReservingTheId() throws IOException {
        ObjectNode first = page(1, 0, 2, "next");
        ((ObjectNode) first.get("items").get(0)).put("name", "Strepsils Honey & Lemon").remove("price");
        ((ObjectNode) first.get("items").get(1)).put("name", "USB-C Charger").remove("price");
        var stats = new AttemptStats();
        var result = scraper(uri -> uri.getHost().equals("wolt.com") ? HOME :
                uri.getQuery().contains("page_token") ? page(2, 0, 1, null).toString() : first.toString())
                .catalogue(Instant.MAX, stats);
        assertThat(result.products()).extracting(ScrapedProduct::name).containsExactly("Fruit 0");
        assertThat(stats.getFiltered()).isEqualTo(2);
        assertThat(stats.getDuplicates()).isZero();
        assertThat(stats.getKnownMissing()).isZero();
    }

    @Test
    void auditCapturesOnlySelectedFieldsAndIdsAndKeepsTheFirstEligibleCopy(@TempDir Path directory)
            throws IOException {
        LocalDate day = LocalDate.of(2026, 12, 26);
        Files.writeString(directory.resolve("targets.json"), """
                {"through":"2026-12-26","cards":{"test":["0"]}}""");
        WoltCardAudit audit = new WoltCardAudit(json.findAndRegisterModules(), directory.toString());
        UUID run = UUID.randomUUID();
        assertThat(audit.forNight(day.plusDays(1), "test", run)).isSameAs(WoltCardAudit.Sample.NONE);
        assertThat(audit.forNight(day, "other", run)).isSameAs(WoltCardAudit.Sample.NONE);
        assertThat(new WoltCardAudit(json, "").forNight(day, "test", run)).isSameAs(WoltCardAudit.Sample.NONE);

        ObjectNode first = page(1, 0, 2, "next");
        ObjectNode fruit = (ObjectNode) first.get("items").get(0);
        fruit.put("price", 600).put("original_price", 700).put("name", "Private field");
        fruit.putObject("disabled_info").put("reason", "Private field");
        fruit.putObject("sell_by_weight_config").put("grams_per_step", 500).put("price_per_kg", 600);
        var stats = new AttemptStats(null, true, audit.forNight(day, "test", run));
        var result = scraper(uri -> uri.getHost().equals("wolt.com") ? HOME :
                uri.getQuery().contains("page_token") ? page(2, 0, 1, null).toString() : first.toString())
                .catalogue(Instant.MAX, stats);
        assertThat(result.products()).hasSize(2);
        assertThat(result.products().getFirst().promoPrice()).isEqualByComparingTo("3.00");
        var rows = Files.readAllLines(directory.resolve(run + ".jsonl"));
        assertThat(rows).hasSize(2).noneMatch(line -> line.contains("Private field"));
        var sample = json.readTree(rows.getFirst());
        assertThat(sample.path("decision").asText()).isEqualTo("SELECTED");
        assertThat(sample.path("grams_per_step").asInt()).isEqualTo(500);
        assertThat(sample.path("price_per_kg").asInt()).isEqualTo(600);
        assertThat(sample.path("original_price").asInt()).isEqualTo(700);
        assertThat(sample.path("disabled").asBoolean()).isTrue();
        assertThat(json.readTree(rows.getLast()).path("decision").asText()).isEqualTo("DUPLICATE");
    }

    @Test
    void followsEveryPageOfEligibleLeavesWithoutFullLoadingAndDeduplicatesAcrossPages() throws IOException {
        var requests = new ArrayList<String>();
        var scraper = scraper(uri -> {
            if (uri.getHost().equals("wolt.com")) {
                return HOME;
            }
            assertThat(uri.getPath()).endsWith("/test/assortment/categories/slug/fruit");
            requests.add(uri.getRawQuery());
            return switch (requests.size()) {
                case 1 -> page(1, 0, 250, "t2").toString();
                case 2 -> page(2, 249, 499, "t3").toString();
                case 3 -> page(3, 499, 501, null).toString();
                default -> throw new AssertionError(uri);
            };
        });
        var result = scraper.catalogue();
        assertThat(requests).containsExactly("language=en", "language=en&page_token=t2", "language=en&page_token=t3");
        assertThat(result.minimumOrder()).isEqualByComparingTo("9.00");
        assertThat(result.products()).hasSize(501).extracting(ScrapedProduct::externalId).doesNotHaveDuplicates();
        assertThat(result.products().getLast().externalId()).isEqualTo("500");
        assertThat(result.products()).extracting(ScrapedProduct::category).containsOnly("Food / Fresh / Fruit");
    }

    @Test
    void pricesWeightByStepAndConvertsThePromotionEndToCyprusTime() throws IOException {
        ObjectNode page = page(1, 0, 2, null);
        var weight = (ObjectNode) page.get("items").get(0);
        weight.put("price", 185).put("original_price", 250);
        weight.putObject("sell_by_weight_config").put("grams_per_step", 1500).put("price_per_kg", 185);
        weight.putObject("item_price_discount_validity_period").put("end_date", "2026-07-01T22:30:00Z");
        var pack = (ObjectNode) page.get("items").get(1);
        pack.put("name", "Juice 6 x 330ml").put("is_wolt_plus_only", true);

        var products = scraper(uri -> uri.getHost().equals("wolt.com") ? HOME : page.toString()).scrape();
        var fruit = products.getFirst();
        assertThat(fruit.pack()).isEqualTo(Pack.of("1500", PackUnit.G));
        assertThat(fruit.regularPrice()).isEqualByComparingTo("3.75");
        assertThat(fruit.promoPrice()).isEqualByComparingTo("2.78");
        assertThat(fruit.promoUntil()).isEqualTo("2026-07-02");
        assertThat(fruit.available()).isTrue();
        var juice = products.getLast();
        assertThat(juice.pack()).isEqualTo(Pack.of("1980", PackUnit.ML));
        assertThat(juice.regularPrice()).isEqualByComparingTo("1.00");
        assertThat(juice.promoPrice()).isNull();
        assertThat(juice.available()).isFalse();
    }

    private WoltScraper scraper(PricingHttpClient http) {
        return new WoltScraper("WOLT_TEST", "test", (uri, deadline, stats) -> http.get(uri), json, filter);
    }

    private ObjectNode page(int number, int start, int end, String next) {
        var page = json.createObjectNode();
        page.putObject("category").put("slug", "fruit");
        page.putObject("metadata").put("page", number).put("next_page_token", next);
        var ids = page.putArray("categories").addObject().put("id", "c").putArray("item_ids");
        var items = page.putArray("items");
        for (int i = start; i < end; i++) {
            ids.add(Integer.toString(i));
            items.addObject().put("id", Integer.toString(i)).put("name", "Fruit " + i)
                    .put("price", 100).putNull("disabled_info").put("is_wolt_plus_only", false);
        }
        return page;
    }
}
