-- NULL means no measurement (e.g. pre-V15 imports, killed process or failed diff).
ALTER TABLE scrape_run
    ADD COLUMN trigger_type VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN'
        CHECK (trigger_type IN ('UNKNOWN','MANUAL','SCHEDULED','WOLT_NIGHT')),
    ADD COLUMN requests INTEGER,
    ADD COLUMN response_bytes BIGINT,
    ADD COLUMN http_ms BIGINT,
    ADD COLUMN delay_ms BIGINT,
    ADD COLUMN pause_ms BIGINT,
    ADD COLUMN categories INTEGER,
    ADD COLUMN categories_done INTEGER,
    ADD COLUMN pages INTEGER,
    ADD COLUMN declared INTEGER,
    ADD COLUMN received INTEGER,
    ADD COLUMN filtered INTEGER,
    ADD COLUMN duplicates INTEGER,
    ADD COLUMN known_missing INTEGER,
    ADD COLUMN unique_seen INTEGER,
    ADD COLUMN previous_size INTEGER,
    ADD COLUMN new_products INTEGER,
    ADD COLUMN returned INTEGER,
    ADD COLUMN availability_changed INTEGER,
    ADD COLUMN pack_changed INTEGER,
    ADD COLUMN comparable INTEGER,
    ADD COLUMN increased INTEGER,
    ADD COLUMN decreased INTEGER,
    ADD COLUMN mean_change_pct NUMERIC(18,6),
    ADD COLUMN promo_started INTEGER,
    ADD COLUMN promo_ended INTEGER,
    ADD COLUMN catalog_size INTEGER,
    ADD COLUMN unavailable INTEGER,
    ADD COLUMN matched INTEGER;
UPDATE scrape_run SET trigger_type = 'WOLT_NIGHT' WHERE wolt_night IS NOT NULL;
CREATE INDEX idx_scrape_run_started ON scrape_run(started_at);

-- A scheduler failure may precede the creation of a run.
CREATE TABLE scrape_error (
    id BIGSERIAL PRIMARY KEY,
    run_id UUID REFERENCES scrape_run(id) ON DELETE CASCADE,
    occurred_at TIMESTAMPTZ NOT NULL,
    stage VARCHAR(24) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    http_status INTEGER CHECK (http_status BETWEEN 100 AND 599),
    reason VARCHAR(256) NOT NULL,
    scheduler_store VARCHAR(48),
    scheduler_source VARCHAR(16),
    CHECK (run_id IS NOT NULL OR stage = 'SCHEDULER')
);
CREATE INDEX idx_scrape_error_time ON scrape_error(occurred_at);
CREATE INDEX idx_scrape_error_run ON scrape_error(run_id);

CREATE SCHEMA monitoring;
REVOKE ALL ON SCHEMA monitoring FROM PUBLIC;

-- Never project raw legacy exception text, URLs, product IDs, or credentials.
CREATE VIEW monitoring.runs AS
SELECT r.id AS run_id, s.code AS store,
       CASE WHEN s.wolt_slug IS NULL THEN 'DIRECT' ELSE 'WOLT' END AS source,
       r.started_at, r.finished_at, extract(epoch FROM r.finished_at - r.started_at) AS duration_s,
       r.trigger_type, r.wolt_night, r.wolt_window, r.wolt_attempt, r.status, r.failure_kind,
       r.requests, r.response_bytes, r.http_ms, r.delay_ms, r.pause_ms, r.categories, r.categories_done,
       r.categories - r.categories_done AS categories_pending, r.pages, r.declared, r.received,
       r.filtered, r.duplicates, r.known_missing, r.unique_seen, r.previous_size,
       CASE WHEN r.status IN ('FAILED','ABORTED') AND r.previous_size > 0 AND r.unique_seen IS NOT NULL
            THEN greatest(0, r.previous_size - r.unique_seen) END AS estimated_gap,
       r.items_found, r.new_products, r.returned, r.removed, r.price_changed,
       r.availability_changed, r.pack_changed, r.comparable, r.increased, r.decreased,
       r.mean_change_pct, r.promo_started, r.promo_ended, r.catalog_size, r.unavailable, r.matched
FROM scrape_run r JOIN store s ON s.id = r.store_id;

CREATE VIEW monitoring.errors AS
SELECT e.occurred_at, e.run_id, coalesce(r.store, e.scheduler_store, 'WOLT') AS store,
       coalesce(r.source, e.scheduler_source) AS source,
       coalesce(r.trigger_type, 'SCHEDULER') AS trigger_type, coalesce(r.status, 'FAILED') AS status,
       r.wolt_night, r.wolt_window, r.wolt_attempt, e.stage, e.kind, e.http_status, e.reason
FROM scrape_error e LEFT JOIN monitoring.runs r ON r.run_id = e.run_id;

-- One row per planned venue, including venues with no attempts. Work includes retries.
CREATE VIEW monitoring.night_store AS
SELECT q.night, s.code AS store, coalesce(q.final_status, 'PENDING') AS status,
       count(r.id) AS attempts, min(r.started_at) AS first_request_at, max(r.finished_at) AS last_finished_at,
       sum(extract(epoch FROM r.finished_at - r.started_at)) AS work_s,
       sum(r.requests) AS requests, sum(r.response_bytes) AS response_bytes,
       sum(r.http_ms) AS http_ms, sum(r.delay_ms) AS delay_ms, sum(r.pause_ms) AS pause_ms,
       max(r.items_found) FILTER (WHERE r.status = 'SUCCESS') AS products,
       count(r.id) FILTER (WHERE r.requests IS NULL) AS unmeasured_attempts
FROM wolt_queue q JOIN store s ON s.id = q.store_id
LEFT JOIN scrape_run r ON (r.wolt_night, r.store_id) = (q.night, q.store_id)
GROUP BY q.night, s.code, q.final_status;

CREATE VIEW monitoring.nights AS
SELECT n.night, n.finished_at, n.planned, n.succeeded, n.failed, n.unfinished,
       extract(epoch FROM max(v.last_finished_at) - min(v.first_request_at)) AS elapsed_s,
       sum(v.work_s) AS work_s, sum(v.attempts) AS attempts, sum(v.requests) AS requests,
       sum(v.response_bytes) AS response_bytes, sum(v.products) AS products,
       sum(v.unmeasured_attempts) AS unmeasured_attempts
FROM wolt_night n LEFT JOIN monitoring.night_store v ON v.night = n.night
GROUP BY n.night;

-- Alerts use the local night even when the database runs in UTC. Give the scheduler time to commit.
CREATE VIEW monitoring.alerts AS
WITH local_time AS (SELECT now() AT TIME ZONE 'Asia/Nicosia' AS t)
SELECT (st.blocked_status IS NOT NULL OR EXISTS (
           SELECT FROM wolt_access_alert WHERE occurred_at > now() - interval '2 minutes'))::int AS blocked,
       (st.consecutive_429 = 2 AND st.retry_at > now())::int AS repeated_429,
       (st.stopped_until > now() - interval '2 minutes')::int AS stopped,
       (t::time >= time '00:05' AND n.night IS NULL)::int AS missed,
       (t::time >= time '06:35' AND n.night IS NOT NULL AND n.finished_at IS NULL)::int AS overdue,
       coalesce((n.failed > 0)::int, 0) AS failed,
       coalesce((n.unfinished > 0)::int, 0) AS unfinished,
       coalesce(((n.failed + n.unfinished) * 10 > n.planned)::int, 0) AS incomplete,
       EXISTS (SELECT FROM scrape_error WHERE kind = 'SANITY' AND occurred_at > now() - interval '15 minutes')::int AS sanity,
       EXISTS (SELECT FROM scrape_run WHERE trigger_type = 'SCHEDULED' AND status = 'FAILED'
                AND finished_at > now() - interval '15 minutes')::int AS direct_failed
FROM local_time CROSS JOIN wolt_source_state st LEFT JOIN wolt_night n ON n.night = t::date;
