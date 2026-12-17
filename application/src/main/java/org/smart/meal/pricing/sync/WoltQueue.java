package org.smart.meal.pricing.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.pricing.domain.FailureKind;
import org.smart.meal.pricing.domain.RunStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Repository
class WoltQueue {

    private static final Logger log = LoggerFactory.getLogger(WoltQueue.class);
    private final JdbcTemplate jdbc;

    WoltQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Freeze the plan once. On restart due times and priority come from PostgreSQL. */
    @Transactional
    public void plan(LocalDate night, List<WoltPlan> stores) {
        if (jdbc.update("INSERT INTO wolt_night (night, planned) VALUES (?, ?) ON CONFLICT DO NOTHING",
                night, stores.size()) == 0) {
            return;
        }
        for (WoltPlan store : stores) {
            jdbc.update("""
                    INSERT INTO wolt_queue (night, store_id, due_at, individual, priority)
                    SELECT ?, s.id, ?, ?, coalesce(prev.final_status = 'UNFINISHED', false)
                    FROM store s LEFT JOIN wolt_queue prev ON prev.store_id = s.id AND prev.night = ?
                    WHERE s.code = ?""", night, store.dueAt().atOffset(ZoneOffset.UTC), store.individual(),
                    night.minusDays(1), store.code());
        }
    }

    /** Only the owner of the window lock can do this. No manual or METRO runs carry a wolt_night. */
    void recover(LocalDate night, Instant now) {
        jdbc.update("""
                WITH interrupted AS (
                    UPDATE scrape_run SET status = 'FAILED', failure_kind = 'INTERRUPTED',
                        error = 'Interrupted Wolt attempt', finished_at = ?
                    WHERE wolt_night = ? AND status = 'RUNNING'
                    RETURNING id, finished_at, error
                )
                INSERT INTO scrape_error(run_id, occurred_at, stage, kind, reason)
                SELECT id, finished_at, 'RECOVERY', 'INTERRUPTED', error FROM interrupted""", now.atOffset(ZoneOffset.UTC), night);
    }

    List<WoltQueueItem> items(LocalDate night) {
        return jdbc.query("""
                SELECT s.code, q.due_at, q.individual, q.priority, r.wolt_attempt, r.wolt_window,
                       r.status, r.failure_kind, r.finished_at
                FROM wolt_queue q JOIN store s ON s.id = q.store_id
                LEFT JOIN LATERAL (
                    SELECT wolt_attempt, wolt_window, status, failure_kind, finished_at FROM scrape_run
                    WHERE wolt_night = q.night AND store_id = q.store_id
                    ORDER BY wolt_attempt DESC LIMIT 1
                ) r ON true
                WHERE q.night = ? AND q.final_status IS NULL""", (rs, row) -> {
            String window = rs.getString("wolt_window");
            String status = rs.getString("status");
            String failure = rs.getString("failure_kind");
            OffsetDateTime finished = rs.getObject("finished_at", OffsetDateTime.class);
            return new WoltQueueItem(rs.getString("code"), rs.getObject("due_at", OffsetDateTime.class).toInstant(),
                    rs.getBoolean("individual"), rs.getBoolean("priority"), rs.getInt("wolt_attempt"),
                    window == null ? null : WoltWindow.valueOf(window),
                    status == null ? null : RunStatus.valueOf(status),
                    failure == null ? null : FailureKind.valueOf(failure), finished == null ? null : finished.toInstant());
        }, night);
    }

    /** Also close missed summaries after a restart. Row locking makes concurrent finalization idempotent. */
    @Transactional
    public void finishThrough(LocalDate lastNight, Instant now) {
        List<LocalDate> nights = jdbc.queryForList("""
                SELECT night FROM wolt_night WHERE night <= ? AND finished_at IS NULL
                ORDER BY night FOR UPDATE""", LocalDate.class, lastNight);
        for (LocalDate night : nights) {
            recover(night, now);
            List<WoltQueueItem> items = items(night);
            int succeeded = 0;
            int failed = 0;
            for (var item : items) {
                String status = item.finalStatus();
                if (status.equals("SUCCESS")) {
                    succeeded++;
                } else if (status.equals("FAILED")) {
                    failed++;
                }
                jdbc.update("""
                        UPDATE wolt_queue SET final_status = ?
                        WHERE night = ? AND store_id = (SELECT id FROM store WHERE code = ?)""",
                        status, night, item.code());
            }
            int unfinished = items.size() - succeeded - failed;
            jdbc.update("""
                    UPDATE wolt_night SET finished_at = ?, succeeded = ?, failed = ?, unfinished = ?
                    WHERE night = ?""", now.atOffset(ZoneOffset.UTC), succeeded, failed, unfinished, night);
            log.info("Wolt night {}: {} planned, {} succeeded, {} failed, {} unfinished",
                    night, items.size(), succeeded, failed, unfinished);
        }
    }
}
