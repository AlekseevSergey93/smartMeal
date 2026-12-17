package org.smart.meal.pricing.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.ScrapeRun;
import org.smart.meal.pricing.scraper.AttemptStats;
import org.smart.meal.pricing.scraper.ScraperException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.regex.Pattern;

/** JDBC shares the transaction of the snapshot, catalog diff or failure record respectively. */
@Repository
class RunStatistics {

    private static final Logger log = LoggerFactory.getLogger(RunStatistics.class);
    private static final Pattern HTTP = Pattern.compile("^(?:Wolt )?HTTP [1-5][0-9]{2}\\b");
    private static final Pattern DIAGNOSTIC = Pattern.compile(
            "(?:Missing [0-9]+ Wolt cards in |Unexpected Wolt category response for |Repeated page token for |"
            + "Missing Wolt (?:array|field|query state for) |Invalid Wolt (?:amount|quantity|product data for) |"
            + "Malformed Wolt JSON for |Wolt network error: )[a-zA-Z0-9_-]{1,128}(?: page [0-9]{1,9})?");
    private final JdbcTemplate jdbc;
    private final Clock clock;

    RunStatistics(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Arbitrary exception messages can contain JDBC values, URLs, headers or entire responses. */
    static String reason(Exception e, FailureKind kind) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        var http = HTTP.matcher(message);
        if (http.find()) {
            return http.group();
        }
        if (e instanceof ScraperException && DIAGNOSTIC.matcher(message).matches()) {
            return message.substring(0, Math.min(256, message.length()));
        }
        return kind.name() + " (" + e.getClass().getSimpleName() + ")";
    }

    void download(UUID runId, AttemptStats a) {
        jdbc.update("""
                UPDATE scrape_run r SET requests = ?, response_bytes = ?, http_ms = ?, delay_ms = ?, pause_ms = ?,
                    categories = ?, categories_done = ?, pages = ?, declared = ?, received = ?, filtered = ?,
                    duplicates = ?, known_missing = ?, unique_seen = ?,
                    previous_size = (SELECT count(*) FROM store_product p WHERE p.store_id = r.store_id AND NOT p.is_deleted)
                WHERE r.id = ?""",
                a.getRequests(), a.getResponseBytes(), a.getHttpNanos() / 1_000_000, a.getDelayMs(), a.getPauseMs(),
                a.getCategories(), a.getCategoriesDone(), a.getPages(), a.getDeclared(), a.getReceived(),
                a.getFiltered(), a.getDuplicates(), a.getKnownMissing(), a.getUniqueSeen(), runId);
    }

    /** Compare old active rows before changing pack, availability or prices. Include unchanged prices in the mean. */
    void compare(UUID runId) {
        jdbc.update("""
                WITH pairs AS (
                    SELECT (p.pack_qty, p.pack_unit) IS DISTINCT FROM (s.pack_qty, s.pack_unit) AS resized,
                           p.available <> s.available AS availability,
                           p.promo_price IS NULL AND s.promo_price IS NOT NULL AS started,
                           p.promo_price IS NOT NULL AND s.promo_price IS NULL AS ended,
                           coalesce(p.promo_price, p.regular_price) AS old_price,
                           coalesce(s.promo_price, s.regular_price) AS new_price
                    FROM store_product_snapshot s JOIN store_product p USING (store_id, external_id)
                    WHERE s.run_id = ? AND NOT p.is_deleted
                ), changes AS (
                    SELECT *, CASE WHEN NOT resized AND old_price > 0
                                   THEN (new_price - old_price) * 100 / old_price END AS pct
                    FROM pairs
                )
                UPDATE scrape_run SET (availability_changed, pack_changed, promo_started, promo_ended,
                                       comparable, increased, decreased, mean_change_pct) = (
                    SELECT count(*) FILTER (WHERE availability), count(*) FILTER (WHERE resized),
                           count(*) FILTER (WHERE started), count(*) FILTER (WHERE ended), count(pct),
                           count(*) FILTER (WHERE pct > 0), count(*) FILTER (WHERE pct < 0), avg(pct)
                    FROM changes
                ) WHERE id = ?""", runId, runId);
    }

    void catalog(UUID runId, int inserted, int returned) {
        jdbc.update("""
                UPDATE scrape_run r SET new_products = ?, returned = ?, (catalog_size, unavailable, matched) = (
                    SELECT count(*), count(*) FILTER (WHERE NOT available),
                           count(*) FILTER (WHERE ingredient_id IS NOT NULL AND match_status IN ('AUTO','CONFIRMED'))
                    FROM store_product p WHERE p.store_id = r.store_id AND NOT p.is_deleted
                ) WHERE id = ?""", inserted, returned, runId);
    }

    void error(ScrapeRun run, AttemptStats a) {
        jdbc.update("""
                INSERT INTO scrape_error(run_id, occurred_at, stage, kind, http_status, reason)
                VALUES (?, ?, ?, ?, ?, ?)""", run.getId(), run.getFinishedAt(), a.getStage().name(),
                run.getFailureKind().name(), a.getHttpError(), run.getError());
    }

    void schedulerFailure(String source, String store, RuntimeException failure) {
        log.error("Scheduler failure for {} {} ({})", source, store, failure.getClass().getSimpleName());
        try {
            jdbc.update("""
                    INSERT INTO scrape_error(occurred_at, stage, kind, reason, scheduler_store, scheduler_source)
                    VALUES (?, 'SCHEDULER', 'SCHEDULER', ?, ?, ?)""",
                    OffsetDateTime.now(clock), "Scheduling failed (" + failure.getClass().getSimpleName() + ")",
                    store, source);
        } catch (RuntimeException unavailable) {
            log.warn("Cannot save scheduler failure ({})", unavailable.getClass().getSimpleName());
        }
    }
}
