-- The queue did not exist before V14. A first installation after the 00:05
-- deadline should not page the operator for that morning. Restarts and later
-- upgrades must never reset this guard. Only the boolean result is exposed.
CREATE OR REPLACE VIEW monitoring.alerts AS
WITH local_time AS (SELECT now() AT TIME ZONE 'Asia/Nicosia' AS t)
SELECT (st.blocked_status IS NOT NULL OR EXISTS (
           SELECT FROM wolt_access_alert WHERE occurred_at > now() - interval '2 minutes'))::int AS blocked,
       (st.consecutive_429 = 2 AND st.retry_at > now())::int AS repeated_429,
       (st.stopped_until > now() - interval '2 minutes')::int AS stopped,
       (t::time >= time '00:05' AND n.night IS NULL AND NOT EXISTS (
           SELECT FROM flyway_schema_history
           WHERE version = '14' AND success
             AND installed_on >= (t::date + time '00:05') AT TIME ZONE 'Asia/Nicosia'
       ))::int AS missed,
       (t::time >= time '06:35' AND n.night IS NOT NULL AND n.finished_at IS NULL)::int AS overdue,
       coalesce((n.failed > 0)::int, 0) AS failed,
       coalesce((n.unfinished > 0)::int, 0) AS unfinished,
       coalesce(((n.failed + n.unfinished) * 10 > n.planned)::int, 0) AS incomplete,
       EXISTS (SELECT FROM scrape_error WHERE kind = 'SANITY' AND occurred_at > now() - interval '15 minutes')::int AS sanity,
       EXISTS (SELECT FROM scrape_run WHERE trigger_type = 'SCHEDULED' AND status = 'FAILED'
                AND finished_at > now() - interval '15 minutes')::int AS direct_failed
FROM local_time CROSS JOIN wolt_source_state st LEFT JOIN wolt_night n ON n.night = t::date;
