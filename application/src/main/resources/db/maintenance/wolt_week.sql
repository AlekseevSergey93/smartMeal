-- psql -v first_night=YYYY-MM-DD. A closed window with no plan must not disappear from the denominator.
\set ON_ERROR_STOP on
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL TIME ZONE 'Asia/Nicosia';
\if :{?first_night}
\else
SELECT current_date - CASE WHEN localtime >= time '06:30' THEN 6 ELSE 7 END AS first_night \gset
\endif
SELECT :'first_night'::date + 6 AS last_night \gset

-- The cohort is the roster of the latest planned night in the week, regardless of store.enabled
-- at the time of the report. A week that spans a roster change stays INCOMPLETE.
SELECT coalesce((
    SELECT array_agg(store_id ORDER BY store_id)::text FROM wolt_queue WHERE night = (
        SELECT max(night) FROM wolt_queue WHERE night BETWEEN :'first_night' AND :'last_night')
), '{}') AS cohort \gset

WITH calendar AS (
    SELECT :'first_night'::date + i AS night FROM generate_series(0,6) AS i
), queue AS (
    SELECT q.night, count(*) AS planned,
           array_agg(q.store_id ORDER BY q.store_id) AS roster,
           count(*) FILTER (WHERE q.final_status = 'SUCCESS') AS succeeded,
           count(*) FILTER (WHERE q.final_status = 'FAILED') AS failed,
           count(*) FILTER (WHERE q.final_status = 'UNFINISHED') AS unfinished,
           bool_and((q.final_status = 'SUCCESS') = coalesce(r.status = 'SUCCESS', false)) AS consistent
    FROM wolt_queue q
    LEFT JOIN LATERAL (
        SELECT status FROM scrape_run WHERE (wolt_night, store_id) = (q.night, q.store_id)
        ORDER BY wolt_attempt DESC LIMIT 1
    ) r ON true
    WHERE q.night BETWEEN :'first_night' AND :'last_night'
    GROUP BY q.night
), days AS (
    SELECT c.night, n.planned, n.succeeded, n.failed, n.unfinished, n.attempts, n.requests,
           round(n.elapsed_s / 60, 2) AS elapsed_min, n.unmeasured_attempts,
           CASE WHEN c.night > current_date THEN 'FUTURE'
                WHEN n.night IS NULL AND now() >= c.night + time '06:30' THEN 'NO_PLAN'
                WHEN n.finished_at IS NULL THEN 'PENDING'
                WHEN q.roster IS DISTINCT FROM :'cohort'::uuid[] THEN 'ROSTER'
                WHEN (q.planned, q.succeeded, q.failed, q.unfinished)
                     IS DISTINCT FROM (n.planned, n.succeeded, n.failed, n.unfinished)
                     OR q.consistent IS NOT TRUE THEN 'CHECK'
                ELSE 'FINAL' END AS state
    FROM calendar c LEFT JOIN monitoring.nights n USING (night) LEFT JOIN queue q USING (night)
)
SELECT *, CASE WHEN NOT bool_and(state = 'FINAL') OVER () THEN 'INCOMPLETE'
               WHEN sum(succeeded) OVER () * 100 >= 98 * sum(planned) OVER () THEN 'PASS'
               ELSE 'FAIL' END AS weekly_success,
       cardinality(:'cohort'::uuid[]) AS cohort_stores,
       sum(succeeded) FILTER (WHERE state = 'FINAL') OVER () AS final_successes
FROM days ORDER BY night;

-- Work includes all attempts. Unknown measurements stay visible. A pause is a scheduled cooldown.
SELECT v.night, v.store, v.status, v.attempts, v.attempts - (v.attempts > 0)::int AS repeats,
       round(v.work_s, 1) AS work_s, sum(r.pages) AS pages, v.requests, v.response_bytes,
       v.http_ms, round(v.http_ms / nullif(v.requests, 0), 1) AS ms_per_request,
       v.delay_ms, v.pause_ms, count(*) FILTER (WHERE r.failure_kind = 'NETWORK') AS network_errors,
       count(*) FILTER (WHERE EXISTS (
           SELECT FROM scrape_error e WHERE e.run_id = r.run_id AND e.http_status = 429
       )) AS http_429, v.unmeasured_attempts
FROM monitoring.night_store v
LEFT JOIN monitoring.runs r ON (r.wolt_night, r.store) = (v.night, v.store)
WHERE v.night BETWEEN :'first_night' AND :'last_night'
GROUP BY v.night, v.store, v.status, v.attempts, v.work_s, v.requests, v.response_bytes,
         v.http_ms, v.delay_ms, v.pause_ms, v.unmeasured_attempts
ORDER BY v.night, v.store;

SELECT occurred_at, store, wolt_attempt, wolt_window, stage, kind, http_status, reason
FROM monitoring.errors
WHERE wolt_night BETWEEN :'first_night' AND :'last_night'
   OR (source = 'WOLT' AND trigger_type = 'SCHEDULER'
       AND occurred_at::date BETWEEN :'first_night' AND :'last_night')
ORDER BY occurred_at;

-- Price history is checked at run completion. Comparing old snapshots with today's catalogue is invalid.
WITH inspected AS (
    SELECT r.wolt_night AS night, s.code, r.categories - r.categories_done AS pending,
           r.known_missing, r.declared, r.received, r.filtered, r.duplicates, r.items_found,
           r.previous_size, r.removed, r.catalog_size, r.added,
           count(ss.external_id) AS saved, count(ss.promo_price) AS promos,
           count(*) FILTER (WHERE ss.available) AS available, sum(pg_column_size(ss)) AS row_bytes,
           count(*) FILTER (WHERE ss.store_id <> r.store_id OR ss.regular_price <= 0
               OR ss.promo_price <= 0 OR ss.promo_price >= ss.regular_price OR ss.promo_until < r.wolt_night
               OR ss.url IS DISTINCT FROM s.base_url || '/item-itemid-' || ss.external_id
               OR (ss.regular_price, ss.promo_price) IS DISTINCT FROM (h.regular_price, h.promo_price)
           ) AS bad_rows
    FROM scrape_run r JOIN store s ON s.id = r.store_id
    LEFT JOIN store_product_snapshot ss ON ss.run_id = r.id
    LEFT JOIN store_product p ON p.store_id = r.store_id AND p.external_id = ss.external_id
    LEFT JOIN LATERAL (
        SELECT regular_price, promo_price FROM price_history
        WHERE store_product_id = p.id AND captured_at <= r.finished_at
        ORDER BY captured_at DESC, id DESC LIMIT 1
    ) h ON true
    WHERE r.wolt_night BETWEEN :'first_night' AND :'last_night' AND r.status = 'SUCCESS'
    GROUP BY r.id, s.code
)
SELECT *, CASE WHEN saved > 0 AND saved = items_found AND pending = 0 AND known_missing = 0
                   AND declared = received AND received = filtered + duplicates + saved AND bad_rows = 0
                   AND removed <= previous_size * 0.2 AND catalog_size = previous_size + added - removed
               THEN 'OK' ELSE 'CHECK' END AS verification
FROM inspected ORDER BY night, code;

-- A normal main window. Exclude nights with retries, missing runs or incomplete measurements.
-- New eligible leaves between rollout cohorts are from docs/wolt-leaves-20261219.csv (ranks 1–11 and 13,
-- then 1–25, then 1–53). Refresh after changing the filter.
WITH cycles AS (
    SELECT r.wolt_night, n.planned AS cohort_stores, sum(r.requests) AS requests, sum(r.categories) AS leaves,
           sum(r.pages - r.categories) AS continuations, sum(r.http_ms) AS http_ms,
           extract(epoch FROM max(r.finished_at) - min(r.started_at)) AS seconds
    FROM scrape_run r JOIN wolt_night n ON n.night = r.wolt_night
    WHERE n.night BETWEEN :'first_night' AND :'last_night' AND n.finished_at IS NOT NULL
      AND n.planned = cardinality(:'cohort'::uuid[]) AND n.succeeded = n.planned
      AND r.store_id = ANY(:'cohort'::uuid[])
      AND r.status = 'SUCCESS' AND r.wolt_attempt = 1 AND r.wolt_window = 'MAIN'
      AND r.categories > 0 AND r.pages >= r.categories AND r.requests > 0 AND r.http_ms IS NOT NULL
    GROUP BY r.wolt_night, n.planned HAVING count(*) = n.planned
), forecast AS (
    SELECT stores, count(*) AS measured_nights, sum(http_ms) / sum(requests) AS mean_http_ms,
           sum(seconds) / sum(requests) AS seconds_per_request,
           ceil(avg(requests) + stores - cohort_stores + extra_leaves *
                (1 + sum(continuations) / sum(leaves))) AS estimated_requests
    FROM cycles JOIN (VALUES (12,25,2186), (12,53,4499), (25,53,2313))
        AS rollout(cohort_stores, stores, extra_leaves) USING (cohort_stores)
    GROUP BY cohort_stores, stores, extra_leaves
)
SELECT stores, measured_nights, round(mean_http_ms, 1) AS mean_http_ms, estimated_requests,
       round(estimated_requests * seconds_per_request / 60, 2) AS estimated_minutes,
       round(240 - estimated_requests * seconds_per_request / 60, 2) AS spare_to_four_hours_min
FROM forecast ORDER BY stores;

SELECT pg_relation_size('store_product_snapshot') AS heap_bytes,
       pg_total_relation_size('store_product_snapshot') AS snapshots_with_indexes_bytes,
       pg_database_size(current_database()) AS database_bytes;
COMMIT;
