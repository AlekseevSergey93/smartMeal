-- Estimate the RU/EN pool before PublicationExport. A path in PostgreSQL
-- does not guarantee that the image is present or readable on the server.
BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '2min';

WITH steps AS (
    SELECT s.recipe_id,
           bool_and(coalesce(ru.text, '') ~ '[^[:space:]]'
                AND coalesce(en.text, '') ~ '[^[:space:]]') AS complete
    FROM recipe_step s
    LEFT JOIN recipe_step_i18n ru ON ru.step_id = s.id AND ru.locale = 'ru'
    LEFT JOIN recipe_step_i18n en ON en.step_id = s.id AND en.locale = 'en'
    GROUP BY s.recipe_id
), ingredients AS (
    SELECT i.recipe_id,
           bool_and(coalesce(ru.name, '') ~ '[^[:space:]]'
                AND coalesce(en.name, '') ~ '[^[:space:]]') AS complete
    FROM recipe_ingredient i
    LEFT JOIN ingredient_i18n ru ON ru.ingredient_id = i.ingredient_id AND ru.locale = 'ru'
    LEFT JOIN ingredient_i18n en ON en.ingredient_id = i.ingredient_id AND en.locale = 'en'
    GROUP BY i.recipe_id
), extra_covers AS (
    -- Same stale-photo check as RecipeQueryService.covers.
    SELECT c.recipe_id, c.image_path
    FROM catalog_cover_search c
    JOIN catalog_cover_recipe v ON v.id = c.recipe_id AND v.fingerprint = c.fingerprint
    WHERE c.state = 'COMPLETED'
), candidates AS (
    SELECT en.recipe_id IS NOT NULL AS has_en,
           coalesce(ru.title, '') ~ '[^[:space:]]' AND coalesce(en.title, '') ~ '[^[:space:]]'
               AND s.complete IS TRUE AND i.complete IS TRUE AS bilingual,
           coalesce(r.image_path, c.image_path) IS NOT NULL AS has_cover,
           c.image_path IS NOT NULL AS extra
    FROM recipe r
    LEFT JOIN recipe_i18n ru ON ru.recipe_id = r.id AND ru.locale = 'ru'
    LEFT JOIN recipe_i18n en ON en.recipe_id = r.id AND en.locale = 'en'
    LEFT JOIN steps s ON s.recipe_id = r.id
    LEFT JOIN ingredients i ON i.recipe_id = r.id
    LEFT JOIN extra_covers c ON c.recipe_id = r.id AND r.image_path IS NULL AND r.source_image_url IS NULL
    WHERE r.status = 'ACTIVE' AND r.duplicate_of IS NULL
)
SELECT count(*) AS active_unique,
       count(*) FILTER (WHERE has_en) AS active_en,
       count(*) FILTER (WHERE bilingual) AS complete_pairs,
       count(*) FILTER (WHERE bilingual AND NOT has_cover) AS pairs_missing_cover,
       count(*) FILTER (WHERE bilingual AND extra) AS pairs_with_extra_cover,
       count(*) FILTER (WHERE bilingual AND has_cover) AS pairs_with_cover_path,
       count(*) FILTER (WHERE NOT has_en AND has_cover) AS covered_without_en
FROM candidates;
COMMIT;
