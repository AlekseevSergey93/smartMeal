package org.smart.meal.pricing.sync;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.smart.meal.pricing.PricesUpdated;
import org.smart.meal.pricing.TestStores;
import org.smart.meal.pricing.cost.PriceRecalculationService;
import org.smart.meal.pricing.matching.ProductEnrichmentService;
import org.smart.meal.pricing.domain.Pack;
import org.smart.meal.pricing.domain.PackUnit;
import org.smart.meal.pricing.domain.RunStatus;
import org.smart.meal.pricing.scraper.ProductImportFilter;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.smart.meal.pricing.scraper.StoreScraper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Synchronization of a store against PostgreSQL (ADR-5): every branch of the algorithm. Each test uses its
 * own store, the scraper is a stub returning a prepared catalogue. Enrichment (translation, matching) and
 * recalculation run after the sync asynchronously; they are replaced with mocks so they cannot change the
 * products while a test checks them.
 */
@SpringBootTest
@RecordApplicationEvents
@Import(TestcontainersConfiguration.class)
class StoreSyncServiceTest {

    @MockitoBean
    private ProductEnrichmentService enrichment;

    @MockitoBean
    private PriceRecalculationService recalculation;

    @Autowired
    private StoreSyncService sync;

    @Autowired
    private StatisticsCleanup cleanup;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    private TestStores stores;
    private TestStores.Store store;

    @BeforeEach
    void setUp() {
        stores = new TestStores(jdbc);
        store = stores.store();
    }

    @AfterEach
    void tearDown() {
        stores.deleteTestStores();
    }

    @Test
    @Transactional
    void cleanupMatchesTheConfiguredRulesOfBothWoltStores(@Autowired ProductImportFilter filter) throws IOException {
        for (String code : List.of("SKLAVENITIS_WOLT_KATHOLIKI", "SKLAVENITIS_WOLT_YPSONAS")) {
            UUID id = jdbc.queryForObject("SELECT id FROM store WHERE code = ?", UUID.class, code);
            var branch = new TestStores.Store(id, code);
            for (String rule : filter.wolt()) {
                stores.product(branch, "Excluded").category(rule + " / Child").insert();
            }
            stores.product(branch, "Mocktail").category("Drinks / 0% Beers & Mocktails").insert();
        }
        jdbc.execute("SET LOCAL smartmeal.apply_non_food = 'on'");
        var result = jdbc.queryForList(new ClassPathResource("db/maintenance/non_food.sql")
                .getContentAsString(StandardCharsets.UTF_8));
        assertThat(result).hasSize(2 * (filter.wolt().size() + 1));
        assertThat(jdbc.queryForList("""
                SELECT p.name_original FROM store_product p JOIN store s ON p.store_id = s.id
                WHERE s.code IN ('SKLAVENITIS_WOLT_KATHOLIKI', 'SKLAVENITIS_WOLT_YPSONAS')""", String.class))
                .containsExactly("Mocktail", "Mocktail");
    }

    @Test
    @Transactional
    void legacyCleanupPreservesCookingWineCandidates() throws IOException {
        for (String code : List.of("METRO", "SKLAVENITIS_WOLT_KATHOLIKI")) {
            UUID id = jdbc.queryForObject("SELECT id FROM store WHERE code = ?", UUID.class, code);
            var branch = new TestStores.Store(id, code);
            stores.product(branch, "Dry Red Wine 750ml")
                    .category(code.equals("METRO") ? "Drinks / Wine" : "Drinks / Wines & Champagnes / Red Wines")
                    .insert();
        }
        jdbc.execute("SET LOCAL smartmeal.apply_non_food = 'on'");
        assertThat(jdbc.queryForList(new ClassPathResource("db/maintenance/non_food.sql")
                .getContentAsString(StandardCharsets.UTF_8))).isEmpty();
    }

    @Test
    @Transactional
    void previewAndCleanupAllowTheFirstFilteredRunWithoutWeakeningTheSafetyLimit() throws IOException {
        store = new TestStores.Store(jdbc.queryForObject("SELECT id FROM store WHERE code = 'METRO'", UUID.class),
                "METRO");
        UUID wipes = stores.product(store, "Wipes").category("Baby & Special Diet / BABY CARE")
                .match(null, "REJECTED", null).insert();
        stores.product(store, "Soap").category("Personal Care / Bath").insert();
        stores.product(store, "Baby milk").category("Baby & Special Diet / Baby Food").insert();
        stores.product(store, "Wine 10.0%").category("Drinks / Wine").insert();
        stores.product(store, "Warsteiner Beer Non Alcoholic").category("Drinks / Beer & Cider").externalId("A").insert();
        stores.product(store, "Schweppes Pink Grapefruit 6x330ml").category("Drinks / Spirits & Mixers")
                .externalId("B").insert();
        jdbc.update("INSERT INTO store_product_i18n VALUES (?, 'ru', 'Салфетки')", wipes);
        jdbc.update("""
                INSERT INTO price_history (store_product_id, regular_price, captured_at)
                SELECT id, regular_price, now() FROM store_product WHERE store_id = ?""", store.id());
        UUID oldRunId = UUID.randomUUID();
        jdbc.update("INSERT INTO scrape_run (id, store_id, started_at, status, items_found) VALUES (?, ?, now(), 'SUCCESS', 6)",
                oldRunId, store.id());
        jdbc.update("""
                INSERT INTO store_product_snapshot (run_id, store_id, external_id, name, category, regular_price)
                SELECT ?, store_id, external_id, name_original, category, regular_price FROM store_product
                WHERE store_id = ?""", oldRunId, store.id());

        var beer = new ScrapedProduct("A", "Warsteiner Beer Non Alcoholic", null, "Drinks / Beer & Cider",
                null, null, BigDecimal.ONE, null, null, null);
        var soda = new ScrapedProduct("B", "Schweppes Pink Grapefruit 6x330ml", null, "Drinks / Spirits & Mixers",
                null, null, BigDecimal.ONE, null, null, null);
        var food = scraper(beer, soda);
        assertThat(sync.sync(food).status()).isEqualTo(RunStatus.ABORTED);
        String sql = new ClassPathResource("db/maintenance/non_food.sql").getContentAsString(StandardCharsets.UTF_8);
        var preview = jdbc.queryForList(sql);
        assertThat(preview).hasSize(5);
        var totals = preview.getLast();
        for (String column : List.of("products", "prices", "snapshots", "active")) {
            assertThat(((Number) totals.get(column)).intValue()).isEqualTo(4);
        }
        assertThat(((Number) totals.get("translations")).intValue()).isOne();
        assertThat(((Number) totals.get("manual")).intValue()).isOne();
        assertThat(activeProducts()).isEqualTo(6);
        assertThat(snapshotSize(oldRunId)).isEqualTo(6);

        jdbc.execute("SET LOCAL smartmeal.apply_non_food = 'on'");
        assertThat(jdbc.queryForList(sql)).isEqualTo(preview);
        assertThat(jdbc.queryForList(sql)).isEmpty();
        assertThat(activeProducts()).isEqualTo(2);
        assertThat(snapshotSize(oldRunId)).isEqualTo(2);
        assertThat(run(oldRunId)).containsEntry("items_found", 6);
        for (String table : List.of("price_history", "store_product_i18n")) {
            assertThat(jdbc.queryForList("SELECT * FROM " + table + " WHERE store_product_id = ?", wipes)).isEmpty();
        }
        assertThat(sync.sync(food).status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(sync.sync(food).added()).isZero();
        assertThat(history("A")).hasSize(1);
        assertThat(sync.sync(scraper(soda)).status()).isEqualTo(RunStatus.ABORTED);
    }

    @Test
    void filtersBeforeDeduplicationAndSnapshotEvenForANewScraper() {
        var duplicate = new ScrapedProduct("A", "Dishwasher salt", null, "Home & Cleaning / Salt", null,
                null, BigDecimal.TEN, null, null, null);
        var pet = new ScrapedProduct("B", "Pet food", null, "Pets", null, null, BigDecimal.ONE, null, null, null);
        var medicine = product("A", "Strepsils Vitamin C", "2.00", null);
        var food = product("A", "Table salt", "1.00", null);

        var first = sync.sync(scraper(duplicate, pet, medicine, food));
        assertThat(first.status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(first.itemsFound()).isOne();
        assertThat(snapshotSize(first.runId())).isOne();
        assertThat(activeProducts()).isOne();
        assertThat(productRow("A")).containsEntry("name_original", "Table salt");
        assertThat(history("B")).isEmpty();
        assertThat(sync.sync(scraper(duplicate, pet, food)).added()).isZero();
        assertThat(history("A")).hasSize(1);

        var empty = sync.sync(scraper(pet));
        assertThat(empty.status()).isEqualTo(RunStatus.ABORTED);
        assertThat(snapshotSize(empty.runId())).isZero();
        assertThat(activeProducts()).isOne();
    }

    @Test
    void firstRunInsertsAllProductsWithTheirFirstPrice() {
        SyncOutcome outcome = sync.sync(scraper(
                promo(product("A", "Feta 400g", "4.50", null), "3.99", "-11%", LocalDate.of(2027, 1, 10)),
                product("B", "Rice 1kg", "1.80", Pack.of("1000", PackUnit.G)),
                product("C", "Gammon", "9.90", null)));

        assertThat(outcome.status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(outcome).extracting(SyncOutcome::itemsFound, SyncOutcome::added, SyncOutcome::removed,
                SyncOutcome::priceChanged).containsExactly(3, 3, 0, 0);
        assertThat(run(outcome.runId())).containsEntry("status", "SUCCESS").containsEntry("added", 3);
        assertThat(run(outcome.runId()).get("finished_at")).isNotNull();

        Map<String, Object> feta = productRow("A");
        assertThat(feta.get("name_original")).isEqualTo("Feta 400g");
        assertThat(feta.get("category")).isEqualTo("Pantry / A");
        assertThat((BigDecimal) feta.get("regular_price")).isEqualByComparingTo("4.50");
        assertThat((BigDecimal) feta.get("promo_price")).isEqualByComparingTo("3.99");
        assertThat(feta.get("promo_label")).isEqualTo("-11%");
        assertThat(feta.get("is_deleted")).isEqualTo(false);
        assertThat(feta.get("match_status")).isNull();
        assertThat((BigDecimal) productRow("B").get("pack_qty")).isEqualByComparingTo("1000");
        assertThat(productRow("B").get("pack_unit")).isEqualTo("G");

        assertThat(history("A")).hasSize(1);
        assertThat(history("B")).hasSize(1);
        assertThat(snapshotSize(outcome.runId())).isEqualTo(3);
        assertThat(events.stream(PricesUpdated.class))
                .containsExactly(new PricesUpdated(store.id(), store.code(), outcome.runId(), 3, 0, 0));
    }

    @Test
    void diffAddsNewMarksDisappearedAndRecordsChangedPrices() {
        sync.sync(scraper(six()));
        Instant firstSeen = instant(productRow("A").get("first_seen_at"));

        List<ScrapedProduct> second = new ArrayList<>(six());
        second.set(0, product("A", "Product A", "2.50", null)); // price 1.00 → 2.50
        second.remove(5);                                        // F disappeared (1 of 6 ≤ 20%)
        second.add(product("G", "Product G", "3.00", null));     // new
        SyncOutcome outcome = sync.sync(scraper(second));

        assertThat(outcome.status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(outcome).extracting(SyncOutcome::itemsFound, SyncOutcome::added, SyncOutcome::removed,
                SyncOutcome::priceChanged).containsExactly(6, 1, 1, 1);

        assertThat((BigDecimal) productRow("A").get("regular_price")).isEqualByComparingTo("2.50");
        assertThat(instant(productRow("A").get("first_seen_at"))).isEqualTo(firstSeen);
        assertThat(history("A")).extracting(h -> ((BigDecimal) h.get("regular_price")).toPlainString())
                .containsExactly("1.00", "2.50");
        assertThat(history("B")).hasSize(1);
        assertThat(history("G")).hasSize(1);
        assertThat(productRow("F").get("is_deleted")).isEqualTo(true);
        assertThat(productRow("G").get("is_deleted")).isEqualTo(false);
        assertThat(instant(productRow("B").get("last_seen_at"))).isAfter(firstSeen);
        assertThat(instant(productRow("F").get("last_seen_at"))).isEqualTo(firstSeen);
    }

    @Test
    void productThatAppearsAgainIsRestored() {
        sync.sync(scraper(six()));
        sync.sync(scraper(six().subList(0, 5)));
        assertThat(productRow("F").get("is_deleted")).isEqualTo(true);

        List<ScrapedProduct> third = new ArrayList<>(six());
        third.set(5, product("F", "Product F", "1.20", null));
        SyncOutcome outcome = sync.sync(scraper(third));

        assertThat(outcome).extracting(SyncOutcome::added, SyncOutcome::removed, SyncOutcome::priceChanged)
                .containsExactly(1, 0, 1);
        assertThat(productRow("F").get("is_deleted")).isEqualTo(false);
        assertThat(history("F")).hasSize(2);
        assertThat(run(outcome.runId())).containsEntry("returned", 1).containsEntry("new_products", 0)
                .containsEntry("comparable", 5).containsEntry("increased", 0);
    }

    @Test
    void promotionChangeIsAPriceChangeButLabelChangeIsNot() {
        sync.sync(scraper(six()));
        LocalDate until = LocalDate.of(2027, 1, 31);

        List<ScrapedProduct> promo = new ArrayList<>(six());
        promo.set(0, promo(six().get(0), "0.80", "-20%", until));
        assertThat(sync.sync(scraper(promo)).priceChanged()).isEqualTo(1);

        promo.set(0, promo(six().get(0), "0.80", "1+1", until));
        assertThat(sync.sync(scraper(promo)).priceChanged()).isZero();

        Map<String, Object> a = productRow("A");
        assertThat((BigDecimal) a.get("promo_price")).isEqualByComparingTo("0.80");
        assertThat(a.get("promo_label")).isEqualTo("1+1");
        assertThat(a.get("promo_until")).isEqualTo(java.sql.Date.valueOf(until));
        assertThat(history("A")).extracting(h -> h.get("promo_price") == null ? null
                : ((BigDecimal) h.get("promo_price")).toPlainString()).containsExactly(null, "0.80");

        // the promotion ended: it disappeared from the source
        assertThat(sync.sync(scraper(six())).priceChanged()).isEqualTo(1);
        assertThat(productRow("A").get("promo_price")).isNull();
        assertThat(productRow("A").get("promo_label")).isNull();
    }

    @Test
    void changingTheShelfOrBrandInvalidatesAnAutomaticMatchWithoutLosingTranslation() {
        sync.sync(scraper(six()));
        jdbc.update("""
                UPDATE store_product SET name_en = name_original, match_status = 'AUTO', match_confidence = 1,
                       ingredient_id = (SELECT id FROM ingredient WHERE code = 'beef')
                WHERE store_id = ?""", store.id());
        jdbc.update("UPDATE store_product SET category = 'Pet Products / Dog Food' WHERE store_id = ? AND external_id = 'A'", store.id());
        jdbc.update("UPDATE store_product SET brand = 'Whiskas' WHERE store_id = ? AND external_id = 'B'", store.id());
        sync.sync(scraper(six()));
        for (String id : List.of("A", "B")) {
            assertThat(productRow(id)).containsEntry("name_en", "Product " + id).containsEntry("match_status", null)
                    .containsEntry("ingredient_id", null).containsEntry("match_confidence", null);
        }
        assertThat(productRow("C")).containsEntry("match_status", "AUTO");
    }

    @Test
    void renamedProductIsTranslatedAndMatchedAgainUnlessDecidedManually() {
        sync.sync(scraper(six()));
        jdbc.update("""
                UPDATE store_product SET name_en = name_original, match_status = 'AUTO', match_confidence = 0.9,
                       ingredient_id = (SELECT id FROM ingredient WHERE code = 'feta')
                WHERE store_id = ? AND external_id = 'A'""", store.id());
        jdbc.update("""
                UPDATE store_product SET name_en = name_original, match_status = 'CONFIRMED', match_confidence = 1,
                       ingredient_id = (SELECT id FROM ingredient WHERE code = 'rice')
                WHERE store_id = ? AND external_id = 'B'""", store.id());

        List<ScrapedProduct> renamed = new ArrayList<>(six());
        renamed.set(0, product("A", "Product A new recipe", "1.00", null));
        renamed.set(1, product("B", "Product B new look", "1.00", null));
        renamed.set(2, product("C", "Product C", "1.00", Pack.of("250", PackUnit.G)));
        sync.sync(scraper(renamed));

        Map<String, Object> a = productRow("A");
        assertThat(a.get("name_original")).isEqualTo("Product A new recipe");
        assertThat(a.get("name_en")).isNull();
        assertThat(a.get("match_status")).isNull();
        assertThat(a.get("ingredient_id")).isNull();
        Map<String, Object> b = productRow("B");
        assertThat(b.get("name_en")).isNull();
        assertThat(b.get("match_status")).isEqualTo("CONFIRMED");
        assertThat(b.get("ingredient_id")).isNotNull();
        assertThat((BigDecimal) productRow("C").get("pack_qty")).isEqualByComparingTo("250");
    }

    @Test
    void emptyScrapeAbortsWithoutChanges() {
        sync.sync(scraper(six()));
        events.clear();

        SyncOutcome outcome = sync.sync(scraper(List.of()));

        assertThat(outcome.status()).isEqualTo(RunStatus.ABORTED);
        assertThat(outcome.error()).contains("empty");
        assertThat(run(outcome.runId())).containsEntry("status", "ABORTED").containsEntry("items_found", 0);
        assertThat(activeProducts()).isEqualTo(6);
        assertThat(events.stream(PricesUpdated.class)).isEmpty();
    }

    @Test
    void tooManyDisappearedProductsAbortWithoutChanges() {
        sync.sync(scraper(six()));
        events.clear();

        List<ScrapedProduct> broken = new ArrayList<>(six().subList(0, 4)); // 2 of 6 = 33% > 20%
        broken.set(0, product("A", "Product A", "9.99", null));
        SyncOutcome outcome = sync.sync(scraper(broken));

        assertThat(outcome.status()).isEqualTo(RunStatus.ABORTED);
        assertThat(outcome.error()).contains("2").contains("6");
        assertThat(activeProducts()).isEqualTo(6);
        assertThat((BigDecimal) productRow("A").get("regular_price")).isEqualByComparingTo("1.00");
        assertThat(history("A")).hasSize(1);
        // the raw result is kept for analysis
        assertThat(snapshotSize(outcome.runId())).isEqualTo(4);
        assertThat(events.stream(PricesUpdated.class)).isEmpty();
    }

    @Test
    void scraperFailureMarksTheRunFailed() {
        SyncOutcome outcome = sync.sync(new StoreScraper() {
            @Override
            public String storeCode() {
                return store.code();
            }

            @Override
            public List<ScrapedProduct> scrape() throws IOException {
                throw new IOException("HTTP 503 from https://example.com?token=secret\nAuthorization: Bearer private");
            }
        });

        assertThat(outcome.status()).isEqualTo(RunStatus.FAILED);
        assertThat(outcome.error()).isEqualTo("HTTP 503");
        assertThat(jdbc.queryForObject("SELECT reason FROM monitoring.errors WHERE run_id = ?", String.class,
                outcome.runId())).isEqualTo("HTTP 503");
        assertThat(run(outcome.runId())).containsEntry("status", "FAILED");
        assertThat(run(outcome.runId()).get("finished_at")).isNotNull();
        assertThat(activeProducts()).isZero();
        assertThat(events.stream(PricesUpdated.class)).isEmpty();
    }

    @Test
    void duplicateExternalIdsOfOneScrapeAreKeptOnce() {
        SyncOutcome outcome = sync.sync(scraper(
                product("A", "Product A", "1.00", null),
                product("A", "Product A (again)", "1.10", null)));

        assertThat(outcome.itemsFound()).isEqualTo(1);
        assertThat(productRow("A").get("name_original")).isEqualTo("Product A");
    }

    @Test
    void pricesCountOnceAndIgnoreNewProductsAndChangedPacksEvenAfterSnapshotsExpire() {
        sync.sync(scraper(six()));
        List<ScrapedProduct> updated = new ArrayList<>(six());
        updated.set(0, product("A", "A", "0.80", Pack.of("400", PackUnit.G)));
        updated.set(1, promo(product("B", "B", "1.20", null), "0.50", "Sale", LocalDate.of(2028, 1, 1)));
        updated.set(2, product("C", "C", "2.00", null));
        updated.add(product("G", "G", "3.00", null));
        var result = sync.sync(scraper(updated));
        jdbc.update("DELETE FROM store_product_snapshot WHERE store_id = ?", store.id());
        var row = jdbc.queryForMap("SELECT * FROM monitoring.runs WHERE run_id = ?", result.runId());
        assertThat(row).containsEntry("catalog_size", 7).containsEntry("new_products", 1)
                .containsEntry("pack_changed", 1).containsEntry("comparable", 5).containsEntry("promo_started", 1)
                .containsEntry("increased", 1).containsEntry("decreased", 1).containsEntry("price_changed", 3);
        assertThat((BigDecimal) row.get("mean_change_pct")).isEqualByComparingTo("10");
    }

    @Test
    void failedDiffRollsBackComparisonButRetainsDownloadAndSafeDiagnostic() {
        sync.sync(scraper(six()));
        List<ScrapedProduct> broken = new ArrayList<>(six());
        broken.set(0, product("A", "internal-token", "-1.00", null)); // valid snapshot, violates store_product check
        broken.add(product("G", "G", "1.00", null));
        var result = sync.sync(scraper(broken));
        assertThat(result.status()).isEqualTo(RunStatus.FAILED);
        assertThat(activeProducts()).isEqualTo(6);
        assertThat(history("A")).hasSize(1);
        assertThat(snapshotSize(result.runId())).isEqualTo(7);
        assertThat(run(result.runId())).containsEntry("unique_seen", 7).containsEntry("catalog_size", null)
                .containsEntry("comparable", null).containsEntry("new_products", null);
        assertThat(jdbc.queryForMap("SELECT * FROM monitoring.errors WHERE run_id = ?", result.runId()))
                .containsEntry("stage", "APPLY").containsEntry("kind", "DATABASE");
        assertThat(result.error()).doesNotContain("internal-token", "UPDATE", "store_product");
    }

    @Test
    void snapshotsOlderThanTheRetentionAreDeleted() {
        UUID oldRun = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO scrape_run (id, store_id, started_at, finished_at, status)
                VALUES (?, ?, now() - interval '30 days', now() - interval '30 days', 'SUCCESS')""", oldRun, store.id());
        jdbc.update("""
                INSERT INTO store_product_snapshot (run_id, store_id, external_id, name, regular_price)
                VALUES (?, ?, 'OLD', 'Old product', 1.00)""", oldRun, store.id());

        SyncOutcome outcome = sync.sync(scraper(six()));

        assertThat(snapshotSize(oldRun)).isOne();
        cleanup.clean();
        assertThat(snapshotSize(oldRun)).isZero();
        assertThat(snapshotSize(outcome.runId())).isEqualTo(6);
        assertThat(run(oldRun)).containsEntry("status", "SUCCESS");
    }

    @Test
    void unknownStoreIsAnError() {
        assertThatThrownBy(() -> sync.sync("NO_SUCH_STORE")).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------------------------------------

    @Test
    void onlySelectedBottlesReachTheSnapshotAndManualReviewsAreProtected() {
        var products = new ArrayList<ScrapedProduct>();
        for (String colour : List.of("Red", "White")) {
            for (String price : List.of("2", "3", "4", "5", "6", "7", "8", "9", "10", "13")) {
                String id = colour + price;
                products.add(new ScrapedProduct(id, "Dry " + colour + " Wine " + price, null,
                        "Wine, Champagne / " + colour + " Wines", null, Pack.of("750", PackUnit.ML),
                        new BigDecimal(price), null, null, null));
            }
        }
        var result = sync.sync(scraper(products));
        assertThat(result.status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(snapshotSize(result.runId())).isEqualTo(10);
        assertThat(activeProducts()).isEqualTo(10);
        assertThat(jdbc.queryForList("""
                SELECT i.code FROM store_product p JOIN ingredient i ON i.id=p.ingredient_id
                WHERE p.store_id=? AND p.match_status='AUTO'
                  AND ((p.external_id LIKE 'Red%' AND i.code='wine_red_dry')
                       OR (p.external_id LIKE 'White%' AND i.code='wine_white_dry'))
                """, String.class, store.id())).hasSize(10);
        jdbc.update("""
                UPDATE store_product SET match_status='REJECTED', ingredient_id=null, match_confidence=null
                WHERE store_id=? AND external_id='Red5'""", store.id());
        assertThat(sync.sync(scraper(products)).status()).isEqualTo(RunStatus.SUCCESS);
        assertThat(jdbc.queryForObject("""
                SELECT match_status FROM store_product WHERE store_id=? AND external_id='Red5'
                """, String.class, store.id())).isEqualTo("REJECTED");
    }

    private static List<ScrapedProduct> six() {
        List<ScrapedProduct> products = new ArrayList<>();
        for (String id : List.of("A", "B", "C", "D", "E", "F")) {
            products.add(product(id, "Product " + id, "1.00", null));
        }
        return products;
    }

    private static ScrapedProduct product(String externalId, String name, String price, Pack pack) {
        return new ScrapedProduct(externalId, name, null, "Pantry / " + externalId, "https://example.com/" + externalId,
                pack, new BigDecimal(price), null, null, null);
    }

    private static ScrapedProduct promo(ScrapedProduct p, String price, String label, LocalDate until) {
        return new ScrapedProduct(p.externalId(), p.name(), p.brand(), p.category(), p.url(), p.pack(),
                p.regularPrice(), new BigDecimal(price), label, until);
    }

    private StoreScraper scraper(ScrapedProduct... products) {
        return scraper(List.of(products));
    }

    private StoreScraper scraper(List<ScrapedProduct> products) {
        List<ScrapedProduct> copy = List.copyOf(products);
        return new StoreScraper() {
            @Override
            public String storeCode() {
                return store.code();
            }

            @Override
            public List<ScrapedProduct> scrape() {
                return copy;
            }
        };
    }

    private static Instant instant(Object timestamp) {
        return ((Timestamp) timestamp).toInstant();
    }

    private Map<String, Object> productRow(String externalId) {
        return jdbc.queryForMap("SELECT * FROM store_product WHERE store_id = ? AND external_id = ?",
                store.id(), externalId);
    }

    private List<Map<String, Object>> history(String externalId) {
        return jdbc.queryForList("""
                SELECT h.* FROM price_history h JOIN store_product p ON p.id = h.store_product_id
                WHERE p.store_id = ? AND p.external_id = ? ORDER BY h.id""", store.id(), externalId);
    }

    private Map<String, Object> run(UUID runId) {
        return jdbc.queryForMap("SELECT * FROM scrape_run WHERE id = ?", runId);
    }

    private int snapshotSize(UUID runId) {
        return jdbc.queryForObject("SELECT count(*) FROM store_product_snapshot WHERE run_id = ?", Integer.class, runId);
    }

    private int activeProducts() {
        return jdbc.queryForObject("SELECT count(*) FROM store_product WHERE store_id = ? AND NOT is_deleted",
                Integer.class, store.id());
    }
}
