-- Offline, opt-in migration for the initial product-filter rules. See docs/domain/pricing.md.
-- A single statement uses the same snapshot for the report and both deletes. Default: report only.
WITH stores AS (
    SELECT id, code, code = 'METRO' AS metro
    FROM store
    WHERE code IN ('METRO', 'SKLAVENITIS_WOLT_KATHOLIKI', 'SKLAVENITIS_WOLT_YPSONAS')
), categories AS (
    SELECT store_id, category FROM store_product WHERE store_id IN (SELECT id FROM stores)
    UNION
    SELECT store_id, category FROM store_product_snapshot WHERE store_id IN (SELECT id FROM stores)
), normalized AS (
    SELECT s.code, s.metro, c.store_id, c.category,
           regexp_replace(trim(regexp_replace(lower(category), '\s+', ' ', 'g')), ' *([/,]) *', '\1', 'g') AS path
    FROM categories c JOIN stores s ON s.id = c.store_id
), excluded AS (
    SELECT *,
           CASE WHEN metro AND path IN ('drinks/beer & cider', 'drinks/spirits & mixers', 'drinks/wine')
                THEN '(^|[^a-z0-9.,])(non[ -]?alcoholic|alcohol[ -]?free|zero alcohol|0([.,]0+)? *%)([^a-z0-9]|$)'
                     || CASE WHEN path = 'drinks/spirits & mixers'
                             THEN '|^(schweppes pink grapefruit|tonic water|soda water|ginger ale)\M'
                             -- Keep potential dry wines for the price and pack check at the next sync.
                             WHEN path = 'drinks/wine' THEN '|\mdry\M'
                             ELSE '' END
           END AS keep_name
    FROM normalized
    WHERE path !~ '^(drinks/(wines & champagnes|alcoholic beverages)|alcohol|alcoholic beverages)/(.*/)?(red|white) wines?$'
      AND (path ~ '^(personal care|home & cleaning|pets|baby food|baby milk|alcohol|alcoholic beverages)(/|$)'
       OR (metro AND (path ~ '^baby & special diet/baby (care|food)(/|$)'
                      OR path ~ '^drinks/(beer & cider|spirits & mixers|wine)(/|$)'))
       OR (NOT metro AND (
           path ~ '^(baby|pet pantry|home essentials|sun care|cosmetics & personal hygiene products|laundry,cleaning & paper|stationary|stationery)(/|$)'
           OR path ~ '^drinks/(beers|apple ciders|alcoholic beverages|wines & champagnes)(/|$)')))
), products AS (
    SELECT p.id, e.code, e.category, p.is_deleted, p.match_status
    FROM store_product p JOIN excluded e USING (store_id, category)
    WHERE e.keep_name IS NULL OR trim(p.name_original) !~* e.keep_name
), snapshots AS (
    -- Classify each historical row independently, as an external ID may have changed departments.
    SELECT s.run_id, s.external_id, e.code, e.category
    FROM store_product_snapshot s JOIN excluded e USING (store_id, category)
    WHERE e.keep_name IS NULL OR trim(s.name) !~* e.keep_name
), removed_snapshots AS (
    DELETE FROM store_product_snapshot s USING snapshots t
    WHERE current_setting('smartmeal.apply_non_food', true) = 'on'
      AND (s.run_id, s.external_id) = (t.run_id, t.external_id)
), removed_products AS (
    -- price_history and store_product_i18n reference the product with ON DELETE CASCADE.
    DELETE FROM store_product p USING products t
    WHERE current_setting('smartmeal.apply_non_food', true) = 'on' AND p.id = t.id
), totals AS (
    SELECT code, category, count(*) AS products, count(*) FILTER (WHERE NOT is_deleted) AS active,
           count(*) FILTER (WHERE match_status IN ('CONFIRMED', 'REJECTED')) AS manual,
           sum((SELECT count(*) FROM price_history WHERE store_product_id = p.id)) AS prices,
           sum((SELECT count(*) FROM store_product_i18n WHERE store_product_id = p.id)) AS translations,
           0 AS snapshots
    FROM products p GROUP BY code, category
    UNION ALL
    SELECT code, category, 0, 0, 0, 0, 0, count(*) FROM snapshots GROUP BY code, category
)
SELECT code, coalesce(category, 'TOTAL') AS category, sum(products) AS products, sum(active) AS active,
       sum(manual) AS manual, sum(prices) AS prices, sum(translations) AS translations, sum(snapshots) AS snapshots
FROM totals GROUP BY ROLLUP (code, category) HAVING code IS NOT NULL
ORDER BY code, grouping(category), category;
