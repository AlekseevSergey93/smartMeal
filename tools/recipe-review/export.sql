-- Output one JSON object per line with psql -XqAt -v ON_ERROR_STOP=1.
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
SELECT json_build_object('review_amounts', EXISTS (
    SELECT 1 FROM flyway_schema_history WHERE version = '24' AND success
), 'review_sources', EXISTS (
    SELECT 1 FROM flyway_schema_history WHERE version = '28' AND success
), 'review_yields', EXISTS (
    SELECT 1 FROM flyway_schema_history WHERE version = '31' AND success
), 'dictionary', json_object_agg(i.code, json_build_object(
    'ru', t.name, 'category', i.category, 'kcal', i.kcal_100, 'p', i.protein_100,
    'f', i.fat_100, 'c', i.carbs_100, 'fiber', i.fiber_100, 'piece', i.grams_per_piece,
    'density', i.density_g_per_ml, 'source', i.nutrient_source, 'fdc', i.fdc_id,
    'query', i.fdc_query, 'weights', (SELECT json_object_agg(w.unit, w.grams)
        FROM ingredient_unit_weight w WHERE w.ingredient_id = i.id)) ORDER BY i.code))
FROM ingredient i LEFT JOIN ingredient_i18n t ON t.ingredient_id = i.id AND t.locale = 'ru';

SELECT row_to_json(s) FROM (
    SELECT r.id, r.status, r.duplicate_of, r.source_url AS url, t.title, r.meal_category AS category,
           r.servings, r.source_kcal AS src, r.kcal_portion AS kcal, r.protein_portion AS p,
           r.fat_portion AS f, r.carbs_portion AS c, r.fiber_portion AS fiber,
           (to_jsonb(r)->>'usda_recalculated')::boolean AS usda_recalculated,
           rr.payload->'nutrition' AS nutrition,
           rr.payload->>'recipeYield' AS yield, rr.payload->'recipeIngredient' AS original,
           CASE WHEN r.status = 'NEEDS_REVIEW' THEN
               (SELECT string_agg(step->>'text', ' ') FROM jsonb_array_elements(rr.payload->'recipeInstructions') step)
           END AS steps, lines.items, lines.total, lines.complete
    FROM recipe r
    LEFT JOIN recipe_i18n t ON t.recipe_id = r.id AND t.locale = 'ru'
    LEFT JOIN raw_recipe rr ON rr.url = r.source_url
    CROSS JOIN LATERAL (
        SELECT json_agg(json_build_array(ri.name, ri.quantity, ri.unit, ri.grams_per_portion,
                                         i.code, ri.to_taste, ri.original_text,
                                         to_jsonb(ri)->'edible_grams_per_portion') ORDER BY ri.position) AS items,
               sum(CASE WHEN ri.to_taste AND ri.quantity IS NULL THEN 0
                        ELSE round(ri.grams_per_portion / 100, 6) * i.kcal_100 END) AS total,
               bool_and(ri.ingredient_id IS NOT NULL AND ((ri.to_taste AND ri.quantity IS NULL)
                   OR ri.grams_per_portion = 0 OR (ri.grams_per_portion IS NOT NULL
                   AND i.kcal_100 IS NOT NULL AND i.protein_100 IS NOT NULL
                   AND i.fat_100 IS NOT NULL AND i.carbs_100 IS NOT NULL))) AS complete
        FROM recipe_ingredient ri LEFT JOIN ingredient i ON i.id = ri.ingredient_id
        WHERE ri.recipe_id = r.id
    ) lines
    WHERE r.status = 'NEEDS_REVIEW' OR (r.status = 'ACTIVE' AND r.source = 'EDA_RU')
    ORDER BY r.source_url
) s;
COMMIT;
