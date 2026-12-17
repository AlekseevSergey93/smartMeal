package org.smart.meal.pricing;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/** Inserts stores and store products directly (bypassing the sync) for pricing tests. */
public final class TestStores {

    private final JdbcTemplate jdbc;

    public TestStores(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A new store with a unique code ({@code TEST_…}); returns its id. */
    public Store store(String locale, String type, boolean enabled) {
        UUID id = UUID.randomUUID();
        String code = "TEST_" + id.toString().substring(0, 8).toUpperCase();
        jdbc.update("INSERT INTO store (id, code, name, type, locale, enabled) VALUES (?, ?, ?, ?, ?, ?)",
                id, code, "Test store " + code, type, locale, enabled);
        return new Store(id, code);
    }

    public Store store() {
        return store("en", "OFFLINE", true);
    }

    public ProductBuilder product(Store store, String name) {
        return new ProductBuilder(store, name);
    }

    /** Removes everything of the test stores (products, runs, snapshots, history cascade). */
    public void deleteTestStores() {
        jdbc.update("DELETE FROM store_product_snapshot WHERE store_id IN (SELECT id FROM store WHERE code LIKE 'TEST\\_%')");
        jdbc.update("DELETE FROM scrape_run WHERE store_id IN (SELECT id FROM store WHERE code LIKE 'TEST\\_%')");
        jdbc.update("DELETE FROM store_product WHERE store_id IN (SELECT id FROM store WHERE code LIKE 'TEST\\_%')");
        jdbc.update("DELETE FROM store WHERE code LIKE 'TEST\\_%'");
    }

    public record Store(UUID id, String code) {
    }

    public final class ProductBuilder {

        private final Store store;
        private final String name;
        private String externalId = UUID.randomUUID().toString();
        private String nameEn;
        private String category;
        private String packQty;
        private String packUnit;
        private String regularPrice = "1.00";
        private String promoPrice;
        private String ingredientCode;
        private String status;
        private String confidence;
        private boolean deleted;

        private ProductBuilder(Store store, String name) {
            this.store = store;
            this.name = name;
        }

        public ProductBuilder externalId(String externalId) {
            this.externalId = externalId;
            return this;
        }

        public ProductBuilder nameEn(String nameEn) {
            this.nameEn = nameEn;
            return this;
        }

        public ProductBuilder category(String category) {
            this.category = category;
            return this;
        }

        public ProductBuilder pack(String qty, String unit) {
            this.packQty = qty;
            this.packUnit = unit;
            return this;
        }

        public ProductBuilder price(String regular) {
            this.regularPrice = regular;
            return this;
        }

        public ProductBuilder promo(String promo) {
            this.promoPrice = promo;
            return this;
        }

        /** Match state; {@code ingredientCode} may be {@code null} (no suggestion). */
        public ProductBuilder match(String ingredientCode, String status, String confidence) {
            this.ingredientCode = ingredientCode;
            this.status = status;
            this.confidence = confidence;
            return this;
        }

        public ProductBuilder deleted() {
            this.deleted = true;
            return this;
        }

        public UUID insert() {
            UUID id = UUID.randomUUID();
            Timestamp now = Timestamp.from(Instant.now());
            jdbc.update("""
                            INSERT INTO store_product (id, store_id, external_id, name_original, name_en, category, pack_qty,
                                                       pack_unit, regular_price, promo_price, ingredient_id,
                                                       match_confidence, match_status, is_deleted, first_seen_at,
                                                       last_seen_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, (SELECT id FROM ingredient WHERE code = ?), ?, ?, ?, ?, ?)
                            """,
                    id, store.id(), externalId, name, nameEn, category, decimal(packQty), packUnit, decimal(regularPrice),
                    decimal(promoPrice), ingredientCode, decimal(confidence), status, deleted, now, now);
            return id;
        }

        private static BigDecimal decimal(String value) {
            return value == null ? null : new BigDecimal(value);
        }
    }
}
