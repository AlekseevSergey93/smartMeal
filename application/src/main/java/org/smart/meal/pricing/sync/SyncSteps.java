package org.smart.meal.pricing.sync;

import org.smart.meal.pricing.domain.WineSelection;
import org.smart.meal.pricing.scraper.ScrapedProduct;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Set-based SQL steps of the synchronization (ADR-5). Every step compares the snapshot of the run with
 * {@code store_product} of the store; products are identified by {@code (store_id, external_id)}.
 * The diff steps are run by the caller in one transaction.
 */
@Component
class SyncSteps {

    private static final String INSERT_SNAPSHOT = """
            INSERT INTO store_product_snapshot (run_id, store_id, external_id, name, brand, category, url, pack_qty,
                                                pack_unit, regular_price, promo_price, promo_label, promo_until, available)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String MISSING = """
            FROM store_product p
            WHERE p.store_id = ? AND NOT p.is_deleted
              AND NOT EXISTS (SELECT 1 FROM store_product_snapshot s
                              WHERE s.run_id = ? AND s.external_id = p.external_id)
            """;

    /** New products and their first price in the history, in one statement. */
    private static final String INSERT_NEW = """
            WITH inserted AS (
                INSERT INTO store_product (id, store_id, external_id, name_original, brand, category, url, pack_qty,
                                           pack_unit, regular_price, promo_price, promo_label, promo_until, available, is_deleted,
                                           first_seen_at, last_seen_at)
                SELECT gen_random_uuid(), s.store_id, s.external_id, s.name, s.brand, s.category, s.url, s.pack_qty,
                       s.pack_unit,
                       s.regular_price, s.promo_price, s.promo_label, s.promo_until, s.available, FALSE, ?, ?
                FROM store_product_snapshot s
                WHERE s.run_id = ?
                  AND NOT EXISTS (SELECT 1 FROM store_product p
                                  WHERE p.store_id = s.store_id AND p.external_id = s.external_id)
                RETURNING id, regular_price, promo_price)
            INSERT INTO price_history (store_product_id, regular_price, promo_price, captured_at)
            SELECT id, regular_price, promo_price, ? FROM inserted
            """;

    private static final String RESTORE_RETURNED = """
            UPDATE store_product p SET is_deleted = FALSE
            FROM store_product_snapshot s
            WHERE s.run_id = ? AND p.store_id = s.store_id AND p.external_id = s.external_id AND p.is_deleted
            """;

    /** Changed regular or promo price: the new price is the current one and a new history row. */
    private static final String UPDATE_PRICES = """
            WITH changed AS (
                UPDATE store_product p SET regular_price = s.regular_price, promo_price = s.promo_price
                FROM store_product_snapshot s
                WHERE s.run_id = ? AND p.store_id = s.store_id AND p.external_id = s.external_id AND NOT p.is_deleted
                  AND (p.regular_price, p.promo_price) IS DISTINCT FROM (s.regular_price, s.promo_price)
                RETURNING p.id, p.regular_price, p.promo_price)
            INSERT INTO price_history (store_product_id, regular_price, promo_price, captured_at)
            SELECT id, regular_price, promo_price, ? FROM changed
            """;

    /** Russian names of renamed products are outdated. */
    private static final String DELETE_RENAMED_TRANSLATIONS = """
            DELETE FROM store_product_i18n t
            USING store_product p, store_product_snapshot s
            WHERE t.store_product_id = p.id
              AND s.run_id = ? AND p.store_id = s.store_id AND p.external_id = s.external_id AND p.name_original <> s.name
            """;

    /**
     * Details of all products of the snapshot. A renamed product loses its English name and its automatic
     * match. Brand or department changes also invalidate automatic matches. Manual decisions are kept. SET sees the
     * old row, so {@code p.name_original} is the name before the run.
     */
    private static final String REFRESH_SEEN = """
            UPDATE store_product p SET
                last_seen_at = ?, available = s.available,
                url = s.url, pack_qty = s.pack_qty, pack_unit = s.pack_unit, brand = s.brand, category = s.category,
                promo_label = s.promo_label, promo_until = s.promo_until,
                name_en = CASE WHEN p.name_original = s.name THEN p.name_en END,
                match_status = CASE WHEN p.match_status IN ('CONFIRMED', 'REJECTED')
                    OR (p.name_original, p.brand, p.category) IS NOT DISTINCT FROM (s.name, s.brand, s.category)
                    THEN p.match_status END,
                ingredient_id = CASE WHEN p.match_status IN ('CONFIRMED', 'REJECTED')
                    OR (p.name_original, p.brand, p.category) IS NOT DISTINCT FROM (s.name, s.brand, s.category)
                    THEN p.ingredient_id END,
                match_confidence = CASE WHEN p.match_status IN ('CONFIRMED', 'REJECTED')
                    OR (p.name_original, p.brand, p.category) IS NOT DISTINCT FROM (s.name, s.brand, s.category)
                    THEN p.match_confidence END,
                name_original = s.name
            FROM store_product_snapshot s
            WHERE s.run_id = ? AND p.store_id = s.store_id AND p.external_id = s.external_id
            """;

    private final JdbcTemplate jdbc;

    SyncSteps(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insertSnapshot(UUID runId, UUID storeId, List<ScrapedProduct> products) {
        jdbc.batchUpdate(INSERT_SNAPSHOT, products.stream().map(p -> new Object[]{
                runId, storeId, cut(p.externalId(), 128), cut(p.name(), 512), cut(p.brand(), 128),
                cut(p.category(), 128), cut(p.url(), 1024),
                p.pack() == null ? null : p.pack().qty(), p.pack() == null ? null : p.pack().unit().name(),
                p.regularPrice(), p.promoPrice(), cut(p.promoLabel(), 64), p.promoUntil(), p.available()}).toList());
    }

    void updateMinimumOrder(UUID storeId, BigDecimal minimumOrder) {
        jdbc.update("UPDATE store SET min_order = ? WHERE id = ?", minimumOrder, storeId);
    }

    int countActive(UUID storeId) {
        return jdbc.queryForObject("SELECT count(*) FROM store_product WHERE store_id = ? AND NOT is_deleted",
                Integer.class, storeId);
    }

    /** Active products of the store that are absent from the snapshot. */
    int countMissing(UUID storeId, UUID runId) {
        return jdbc.queryForObject("SELECT count(*) " + MISSING, Integer.class, storeId, runId);
    }

    /** 1a. Products seen for the first time (with their first price in the history). */
    int insertNew(UUID runId, OffsetDateTime now) {
        return jdbc.update(INSERT_NEW, now, now, runId, now);
    }

    /** 1b. Deleted products that appeared again. */
    int restoreReturned(UUID runId) {
        return jdbc.update(RESTORE_RETURNED, runId);
    }

    /** 2. Active products absent from the snapshot. */
    int markMissing(UUID storeId, UUID runId) {
        return jdbc.update("UPDATE store_product SET is_deleted = TRUE WHERE id IN (SELECT p.id " + MISSING + ")",
                storeId, runId);
    }

    /** 3. Changed regular / promo price of active products: update and record in the history. */
    int updatePrices(UUID runId, OffsetDateTime now) {
        return jdbc.update(UPDATE_PRICES, runId, now);
    }

    /** 4. Name, pack, URL, promotion details and {@code last_seen_at} of all products of the snapshot. */
    void refreshSeen(UUID runId, OffsetDateTime now) {
        jdbc.update(DELETE_RENAMED_TRANSLATIONS, runId);
        jdbc.update(REFRESH_SEEN, now, runId);
    }

    /** Upgrade existing pending cards too. Reviewed decisions always win. */
    void matchWines(UUID storeId, List<ScrapedProduct> selected) {
        List<Object[]> rows = selected.stream().filter(p -> WineSelection.shelf(p.category()))
                .map(p -> new Object[]{WineSelection.code(p.category(), p.name()), storeId, p.externalId()})
                .filter(row -> row[0] != null).toList();
        if (rows.isEmpty()) return;
        jdbc.batchUpdate("""
                UPDATE store_product p SET ingredient_id = i.id, match_confidence = 1, match_status = 'AUTO'
                FROM ingredient i WHERE i.code = ? AND p.store_id = ? AND p.external_id = ?
                  AND (p.match_status IS NULL OR p.match_status IN ('AUTO','PENDING'))
                """, rows);
    }

    /** A too long value of a source must not fail the whole run. */
    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
