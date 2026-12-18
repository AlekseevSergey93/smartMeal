-- Read-only check of the latest pilot night, including stores with no attempts.
-- Run after 06:30 Asia/Nicosia, before later manual imports replace the current catalogues.
WITH latest AS (
    SELECT max(night) AS night FROM wolt_night
), attempts AS (
    SELECT n.night, s.id AS store_id, s.code, s.wolt_slug, s.base_url, q.final_status,
           q.store_id IS NOT NULL AS planned, r.id AS run_id, r.started_at
    FROM store s CROSS JOIN latest n
    LEFT JOIN wolt_queue q ON q.night = n.night AND q.store_id = s.id
    LEFT JOIN LATERAL (
        SELECT id, started_at FROM scrape_run
        WHERE store_id = s.id AND (
            (s.wolt_slug IS NOT NULL AND wolt_night = n.night)
            OR (s.code = 'METRO' AND trigger_type = 'SCHEDULED'
                AND (started_at AT TIME ZONE 'Asia/Nicosia')::date = n.night)
        )
        ORDER BY started_at DESC, wolt_attempt DESC LIMIT 1
    ) r ON true
    WHERE s.enabled AND (s.wolt_slug IS NOT NULL OR s.code = 'METRO')
)
SELECT a.night, a.code, a.final_status, r.wolt_attempt, r.status, r.failure_kind,
       r.pages, r.items_found, v.snapshot_size, v.available, v.promos, v.mismatches,
       CASE
         WHEN a.night IS NULL THEN 'WAITING'
         WHEN a.wolt_slug IS NOT NULL AND NOT a.planned THEN 'NOT_PLANNED'
         WHEN a.run_id IS NULL THEN 'NO_ATTEMPT'
         WHEN r.status <> 'SUCCESS' THEN r.status
         WHEN EXISTS (SELECT FROM scrape_run newer WHERE newer.store_id = a.store_id
                      AND newer.status = 'SUCCESS' AND newer.started_at > a.started_at) THEN 'SUPERSEDED'
         WHEN r.items_found IS DISTINCT FROM v.snapshot_size OR v.snapshot_size = 0 OR v.mismatches > 0
           OR r.known_missing IS DISTINCT FROM 0
           OR (a.wolt_slug IS NOT NULL AND r.categories_pending IS DISTINCT FROM 0) THEN 'CHECK'
         WHEN a.wolt_slug IS NOT NULL AND a.final_status IS NULL THEN 'PENDING_SUMMARY'
         WHEN a.wolt_slug IS NOT NULL AND a.final_status <> 'SUCCESS' THEN 'CHECK'
         ELSE 'OK'
       END AS verification
FROM attempts a LEFT JOIN monitoring.runs r ON r.run_id = a.run_id
CROSS JOIN LATERAL (
    SELECT count(*) AS snapshot_size, count(*) FILTER (WHERE ss.available) AS available,
           count(ss.promo_price) AS promos,
           count(*) FILTER (WHERE ss.store_id <> a.store_id OR p.id IS NULL OR p.is_deleted
               OR (ss.regular_price, ss.promo_price, ss.promo_until, ss.available)
                  IS DISTINCT FROM (p.regular_price, p.promo_price, p.promo_until, p.available)
               OR ss.promo_price >= ss.regular_price
               OR (a.wolt_slug IS NOT NULL AND NOT coalesce(starts_with(p.url, a.base_url || '/item-itemid-'), false))
           ) AS mismatches
    FROM store_product_snapshot ss
    LEFT JOIN store_product p ON p.store_id = a.store_id AND p.external_id = ss.external_id
    WHERE ss.run_id = a.run_id
) v
ORDER BY a.code;
