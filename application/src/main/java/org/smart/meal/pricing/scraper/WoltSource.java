package org.smart.meal.pricing.scraper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/** Shared between application instances. Only the HTTP client changes this row. */
@Repository
public class WoltSource {

    private static final String READ = "SELECT * FROM wolt_source_state WHERE id = 1";
    private final JdbcTemplate jdbc;

    WoltSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public State state() {
        return read(READ).orElseThrow();
    }

    Optional<State> tryLock() {
        return read(READ + " FOR UPDATE SKIP LOCKED");
    }

    private Optional<State> read(String sql) {
        return jdbc.query(sql, (rs, row) -> new State(
                rs.getObject("next_request_at", OffsetDateTime.class).toInstant(),
                rs.getObject("retry_at", OffsetDateTime.class).toInstant(),
                rs.getInt("consecutive_429"),
                rs.getObject("stopped_until", OffsetDateTime.class).toInstant(),
                rs.getObject("blocked_status", Integer.class))).stream().findFirst();
    }

    void save(State state, Instant now) {
        jdbc.update("""
                UPDATE wolt_source_state SET next_request_at = ?, retry_at = ?, consecutive_429 = ?,
                       stopped_until = ?, blocked_status = ? WHERE id = 1""",
                state.nextRequestAt.atOffset(ZoneOffset.UTC), state.retryAt.atOffset(ZoneOffset.UTC),
                state.consecutive429, state.stoppedUntil.atOffset(ZoneOffset.UTC), state.blockedStatus);
        if (state.blockedStatus != null) {
            jdbc.update("INSERT INTO wolt_access_alert (occurred_at, http_status) VALUES (?, ?)",
                    now.atOffset(ZoneOffset.UTC), state.blockedStatus);
        }
    }

    public record State(Instant nextRequestAt, Instant retryAt, int consecutive429, Instant stoppedUntil,
                        Integer blockedStatus) {

        public Instant pausedUntil() {
            return retryAt.isAfter(stoppedUntil) ? retryAt : stoppedUntil;
        }
    }
}
