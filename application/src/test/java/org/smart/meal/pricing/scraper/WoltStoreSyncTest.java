package org.smart.meal.pricing.scraper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.optimization.domain.CartOptimizer;
import org.smart.meal.pricing.StoreOfferQuery;
import org.smart.meal.pricing.TestStores;
import org.smart.meal.pricing.cost.PriceRecalculationService;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.RunStatus;
import org.smart.meal.pricing.matching.ProductEnrichmentService;
import org.smart.meal.pricing.sync.PricingProperties;
import org.smart.meal.pricing.sync.StoreSyncService;
import org.smart.meal.shopping.PurchaseItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class WoltStoreSyncTest {

    private static final String KATHOLIKI = "SKLAVENITIS_WOLT_KATHOLIKI";
    private static final String YPSONAS = "SKLAVENITIS_WOLT_YPSONAS";
    private static final String BERRY = "eb671ad2d3611eda2ded17e8";

    @MockitoBean WoltHttpClient http;
    @MockitoBean ProductEnrichmentService enrichment;
    @MockitoBean PriceRecalculationService recalculation;
    @Autowired StoreSyncService sync;
    @Autowired StoreOfferQuery offers;
    @Autowired PricingProperties properties;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private String expectedVenue;
    private boolean missingExcludedCard;
    private enum Defect { MISSING_CARD, WRONG_PAGE, REPEATED_TOKEN, MISSING_TOKEN, WRONG_CATEGORY }

    private Defect defect;
    private boolean soldOut;
    private boolean closed;

    @BeforeEach
    void useRecordedCards() throws IOException {
        when(http.get(any(URI.class), any(), any())).thenAnswer(call -> {
            URI uri = call.getArgument(0);
            boolean katholiki = uri.getPath().contains("sklavenitis-katholiki");
            if (uri.getHost().equals("wolt.com")) {
                String venue = uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1);
                if (expectedVenue != null) {
                    assertThat(uri.getPath()).isEqualTo("/en/cyp/limassol/venue/" + expectedVenue);
                }
                return """
                        <script class="query-state" type="application/json">{"queries":[
                        {"queryKey":["venue","static","%s"],"state":{"data":{"venue":{"currency":"EUR","online":%s},"order_minimum":%d}}},
                        {"queryKey":["venue-assortment","category-listing","%s"],"state":{"data":{"categories":[
                        {"id":"pets","slug":"pet-pantry","name":"Pet Pantry","subcategories":[
                          {"id":"cats","slug":"cats","name":"Cats","subcategories":[]}]},
                        {"id":"garden","slug":"garden","name":"GARDEN  & FLOWER STORE","subcategories":[
                          {"id":"plants","slug":"plants","name":"Outdoor Plants","subcategories":[]}]},
                        {"id":"new","slug":"new","name":"New","subcategories":[]},
                        {"id":"baby","slug":"baby","name":"Baby","subcategories":[
                          {"id":"wipes","slug":"wipes","name":"Wet Wipes","subcategories":[]},
                          {"id":"milk","slug":"milk","name":"Children's Milk","subcategories":[]}]},
                        {"id":"drinks","slug":"drinks","name":"Drinks","subcategories":[
                          {"id":"beer","slug":"beer","name":"Beers","subcategories":[]},
                          {"id":"cider","slug":"cider","name":"Apple Ciders","subcategories":[]},
                          {"id":"wine","slug":"wine","name":"Wines & Champagnes","subcategories":[]},
                          {"id":"spirits","slug":"spirits","name":"Alcoholic Beverages","subcategories":[]},
                          {"id":"zero","slug":"zero","name":"0%% Beers & Mocktails","subcategories":[]}]},
                        {"id":"ff40b3fe5f932d375a188380","slug":"fruits-10","name":"Fruits","subcategories":[]}]}}}]}</script>
                        """.formatted(venue, !closed, defect != null ? 9999 : (katholiki ? 400 : 800), venue);
            }
            if (expectedVenue != null) {
                assertThat(uri.getPath()).contains("/venues/slug/" + expectedVenue + "/assortment/");
            }
            // Every other request (including the excluded departments and their children) fails the test.
            String slug = uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1);
            if (slug.equals("new")) {
                ObjectNode mixed = fixture("new.json");
                if (missingExcludedCard) {
                    ((ObjectNode) mixed.get("categories").get(2)).withArray("item_ids").add("absent");
                }
                return mixed.toString();
            }
            if (slug.equals("zero")) {
                return fixture("zero.json").toString();
            }
            assertThat(uri.getPath()).endsWith("/assortment/categories/slug/fruits-10");
            boolean first = uri.getRawQuery().equals("language=en");
            if (!first) {
                assertThat(uri.getRawQuery()).isEqualTo("language=en&page_token=next%2B%2F%3D");
            }
            ObjectNode page = fixture(first ? "fruits-1.json" : "fruits-2.json");
            if (first) {
                ObjectNode berry = (ObjectNode) page.path("items").get(0);
                berry.put("price", katholiki ? 265 : 350);
                berry.put("original_price", 400);
                berry.putObject("item_price_discount_validity_period").put("end_date", "2099-12-31");
                if (soldOut) {
                    berry.put("purchasable_balance", 0);
                }
            } else if (defect != null) {
                ObjectNode metadata = (ObjectNode) page.get("metadata");
                switch (defect) {
                    case MISSING_CARD -> page.withArray("items").removeAll();
                    case WRONG_PAGE -> metadata.put("page", 3);
                    case REPEATED_TOKEN -> metadata.put("next_page_token", "next+/=");
                    case MISSING_TOKEN -> metadata.remove("next_page_token");
                    case WRONG_CATEGORY -> ((ObjectNode) page.get("category")).put("slug", "another");
                }
            }
            return page.toString();
        });
    }

    private ObjectNode fixture(String name) throws IOException {
        try (var stream = getClass().getResourceAsStream("/pricing/wolt/" + name)) {
            return (ObjectNode) json.readTree(stream);
        }
    }

    @AfterEach
    void cleanSeedStores() {
        String stores = "SELECT id FROM store WHERE code IN (?, ?)";
        for (String table : List.of("store_product_snapshot", "scrape_run", "store_product")) {
            jdbc.update("DELETE FROM " + table + " WHERE store_id IN (" + stores + ")", KATHOLIKI, YPSONAS);
        }
        jdbc.update("UPDATE store SET min_order = NULL WHERE code IN (?, ?)", KATHOLIKI, YPSONAS);
    }

    @Test
    void importsIndependentBranchCataloguesAndPricesCartWithOrderMinimum() {
        for (String code : List.of(KATHOLIKI, YPSONAS)) {
            assertThat(properties.stores()).containsKey(code.toLowerCase(Locale.ROOT));
            assertThat(properties.ownCron(code)).isBlank();
            var first = sync.sync(code);
            assertThat(first.status()).as(first.error()).isEqualTo(RunStatus.SUCCESS);
            assertThat(first.added()).isEqualTo(4);
            var measured = jdbc.queryForMap("SELECT * FROM monitoring.runs WHERE run_id = ?", first.runId());
            assertThat(measured).containsEntry("categories", 3).containsEntry("categories_done", 3)
                    .containsEntry("pages", 4).containsEntry("unique_seen", 4).containsEntry("new_products", 4)
                    .containsEntry("trigger_type", "MANUAL").containsEntry("source", "WOLT");
            assertThat((int) measured.get("filtered")).isPositive();
            assertThat((int) measured.get("received")).isEqualTo(4 + (int) measured.get("filtered")
                    + (int) measured.get("duplicates"));
            assertThat(jdbc.queryForList("SELECT category FROM store_product_snapshot WHERE run_id = ?",
                    String.class, first.runId())).containsExactlyInAnyOrder(
                    "Drinks / 0% Beers & Mocktails", "Fruits", "Fruits", "Fruits");
            var repeat = sync.sync(code);
            assertThat(repeat.status()).isEqualTo(RunStatus.SUCCESS);
            assertThat(repeat.priceChanged()).isZero();
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM price_history h JOIN store_product p ON p.id = h.store_product_id
                JOIN store s ON p.store_id = s.id WHERE s.code IN (?, ?)""", Integer.class, KATHOLIKI, YPSONAS))
                .isEqualTo(8);
        assertThat(jdbc.queryForList("""
                SELECT p.regular_price FROM store_product p JOIN store s ON s.id = p.store_id
                WHERE s.code IN (?, ?) AND p.pack_qty = 1500""", BigDecimal.class, KATHOLIKI, YPSONAS))
                .containsExactly(new BigDecimal("2.78"), new BigDecimal("2.78"));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM store_product p JOIN store s ON s.id = p.store_id
                WHERE s.code IN (?, ?) AND NOT p.available AND NOT p.is_deleted""", Integer.class, KATHOLIKI, YPSONAS))
                .isEqualTo(2);

        UUID ingredient = jdbc.queryForObject("SELECT id FROM ingredient WHERE code = 'egg'", UUID.class);
        jdbc.update("UPDATE store_product SET ingredient_id = ?, match_status = 'CONFIRMED' WHERE external_id = ?",
                ingredient, BERRY);
        var item = new PurchaseItem(UUID.randomUUID(), ingredient, "Test ingredient", new BigDecimal("250"));
        var available = offers.find(List.of(ingredient), AppLocale.EN);
        assertThat(available.offers()).extracting(o -> o.price()).contains(new BigDecimal("2.65"), new BigDecimal("3.50"));
        var plan = CartOptimizer.optimize(List.of(item), available, 1, BigDecimal.ZERO);
        assertThat(plan.options()).singleElement().satisfies(option -> {
            assertThat(option.total()).isEqualByComparingTo("5.30");
            var branch = option.stores().getFirst();
            assertThat(branch.store().code()).isEqualTo(KATHOLIKI);
            assertThat(branch.store().feesExcluded()).isTrue();
            assertThat(branch.lines().getFirst().offer().url()).endsWith("sklavenitis-katholiki/item-itemid-" + BERRY);
        });

        soldOut = true;
        assertThat(sync.sync(KATHOLIKI).status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(offers.find(List.of(ingredient), AppLocale.EN).offers()).hasSize(1);
        soldOut = false;
        assertThat(sync.sync(KATHOLIKI).added()).isZero();
        assertThat(offers.find(List.of(ingredient), AppLocale.EN).offers()).hasSize(2);
    }

    @Test
    @Transactional
    void metroExpressBranchesHaveSeparateCataloguesFromEachOtherAndDirectMetro() {
        var metro = new TestStores.Store(jdbc.queryForObject("SELECT id FROM store WHERE code = 'METRO'", UUID.class),
                "METRO");
        new TestStores(jdbc).product(metro, "Direct offer").externalId(BERRY).price("1.99").insert();

        for (String venue : List.of("metro-express-agias-fylaxeos", "metro-express-mouttagiaka")) {
            expectedVenue = venue;
            String code = "WOLT_" + venue.toUpperCase(Locale.ROOT).replace('-', '_');
            var outcome = sync.sync(code);
            assertThat(outcome.status()).as(outcome.error()).isEqualTo(RunStatus.SUCCESS);
            assertThat(outcome.added()).isEqualTo(4);
            assertThat(jdbc.queryForObject("""
                    SELECT p.url FROM store_product p JOIN store s ON p.store_id = s.id
                    WHERE s.code = ? AND p.external_id = ?""", String.class, code, BERRY))
                    .isEqualTo("https://wolt.com/en/cyp/limassol/venue/" + venue + "/item-itemid-" + BERRY);
        }

        assertThat(jdbc.queryForList("SELECT store_id FROM store_product WHERE external_id = ?", UUID.class, BERRY))
                .hasSize(3).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT regular_price FROM store_product WHERE store_id = ? AND external_id = ?",
                BigDecimal.class, metro.id(), BERRY)).isEqualByComparingTo("1.99");
    }

    @Test
    void closureDoesNotDeleteProductsEvenBelowTheSanityThreshold() {
        assertThat(sync.sync(KATHOLIKI).status()).isEqualTo(RunStatus.SUCCESS);
        var branch = new TestStores.Store(jdbc.queryForObject("SELECT id FROM store WHERE code = ?", UUID.class,
                KATHOLIKI), KATHOLIKI);
        UUID absent = new TestStores(jdbc).product(branch, "Absent during closure").insert();
        closed = true;
        var outcome = sync.sync(KATHOLIKI);
        assertThat(outcome.status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(outcome.removed()).isZero();
        assertThat(jdbc.queryForObject("SELECT is_deleted FROM store_product WHERE id = ?", Boolean.class, absent))
                .isFalse();
        closed = false;
        assertThat(sync.sync(KATHOLIKI).removed()).isOne();
    }

    @Test
    void distinguishesInvalidJsonFromInterruptedDownloadsWithoutApplyingEither() throws IOException {
        assertThat(sync.sync(KATHOLIKI).status()).isEqualTo(RunStatus.SUCCESS);
        org.mockito.Mockito.doReturn("<script class='query-state' type='application/json'>{</script>")
                .doThrow(new ScraperException(FailureKind.INTERRUPTED, "Interrupted"))
                .when(http).get(any(URI.class), any(), any());
        assertThat(sync.sync(KATHOLIKI).failureKind()).isEqualTo(FailureKind.PARSE);
        assertThat(sync.sync(KATHOLIKI).failureKind()).isEqualTo(FailureKind.INTERRUPTED);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM store_product p JOIN store s ON p.store_id = s.id
                WHERE s.code = ? AND NOT p.is_deleted AND s.min_order = 4""", Integer.class, KATHOLIKI)).isEqualTo(4);
    }

    @Test
    void missingCardInExcludedGroupStillFailsThePage() {
        missingExcludedCard = true;
        var failed = sync.sync(KATHOLIKI);
        assertThat(failed.status()).isEqualTo(RunStatus.FAILED);
        assertThat(failed.failureKind()).isEqualTo(FailureKind.VALIDATION);
        assertThat(failed.error()).contains("Missing 1 Wolt cards in new");
        assertThat(jdbc.queryForMap("SELECT * FROM monitoring.runs WHERE run_id = ?", failed.runId()))
                .containsEntry("known_missing", 1).containsEntry("categories_pending", 3)
                .containsEntry("pages", 1).containsEntry("catalog_size", null);
        assertThat(jdbc.queryForMap("SELECT * FROM monitoring.errors WHERE run_id = ?", failed.runId()))
                .containsEntry("stage", "COMPLETENESS").containsEntry("kind", "VALIDATION");
    }

    @ParameterizedTest
    @EnumSource(Defect.class)
    void incompleteLastPagePreservesPricesStockAndMinimum(Defect defect) {
        assertThat(sync.sync(KATHOLIKI).status()).isEqualTo(RunStatus.SUCCESS);
        this.defect = defect;
        soldOut = true;
        var failed = sync.sync(KATHOLIKI);
        assertThat(failed.status()).isEqualTo(RunStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM store_product_snapshot WHERE run_id = ?",
                Integer.class, failed.runId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT s.min_order FROM store s JOIN store_product p ON p.store_id = s.id
                WHERE s.code = ? AND p.external_id = ? AND p.available AND p.promo_price = 2.65
                  AND p.regular_price = 4 AND p.pack_qty = 125 AND p.pack_unit = 'G' AND p.promo_until = DATE '2099-12-31'""",
                BigDecimal.class, KATHOLIKI, BERRY)).isEqualByComparingTo("4.00");
    }
}
