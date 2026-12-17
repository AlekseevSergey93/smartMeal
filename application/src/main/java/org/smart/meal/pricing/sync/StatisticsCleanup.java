package org.smart.meal.pricing.sync;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

/** Independent of the success of the night job. Retain the whole local night while any attempt needs it. */
@Component
class StatisticsCleanup {
    private final JdbcTemplate jdbc;
    private final PricingProperties properties;
    private final LockingTaskExecutor locks;
    private final TransactionTemplate transactions;
    private final Clock clock;

    StatisticsCleanup(JdbcTemplate jdbc, PricingProperties properties, LockingTaskExecutor locks,
                      TransactionTemplate transactions, Clock clock) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.locks = locks;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Scheduled(cron = "${smartmeal.pricing.cleanup-cron:0 45 6 * * *}", zone = "Asia/Nicosia")
    void scheduled() {
        var lock = new LockConfiguration(clock.instant(), "pricing-cleanup", Duration.ofHours(2), Duration.ofMinutes(5));
        locks.executeWithLock((Runnable) this::clean, lock);
    }

    void clean() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        var cutoff = now.minusDays(90);
        var night = cutoff.atZoneSameInstant(WoltWindow.ZONE).toLocalDate();
        transactions.executeWithoutResult(tx -> {
            jdbc.update("""
                    DELETE FROM store_product_snapshot s USING scrape_run r
                    WHERE s.run_id = r.id AND r.started_at < ? AND r.status <> 'RUNNING'""",
                    now.minus(properties.sync().snapshotRetention()));
            jdbc.update("DELETE FROM scrape_error WHERE occurred_at < ?", now.minusDays(30));
            jdbc.update("UPDATE scrape_run SET error = NULL WHERE error IS NOT NULL AND finished_at < ?",
                    now.minusDays(30));
            jdbc.update("DELETE FROM wolt_access_alert WHERE occurred_at < ?", cutoff);
            jdbc.update("""
                    DELETE FROM scrape_run WHERE started_at < ? AND status <> 'RUNNING'
                      AND (wolt_night IS NULL OR wolt_night < ?)""", cutoff, night);
            jdbc.update("""
                    DELETE FROM wolt_queue q WHERE night < ? AND NOT EXISTS (
                        SELECT FROM scrape_run r WHERE (r.wolt_night, r.store_id) = (q.night, q.store_id))""", night);
            jdbc.update("""
                    DELETE FROM wolt_night n WHERE night < ?
                      AND NOT EXISTS (SELECT FROM wolt_queue q WHERE q.night = n.night)""", night);
        });
    }
}
