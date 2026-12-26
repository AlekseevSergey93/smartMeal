-- One record per ID, including IMPORTED and duplicate links, before and after the batch.
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SELECT row_to_json(s) FROM (
    SELECT r.id, r.status, r.duplicate_of, r.source_url AS url, t.title, r.meal_category AS category,
           r.servings, r.source_kcal AS src, r.kcal_portion AS kcal, r.protein_portion AS p,
           r.fat_portion AS f, r.carbs_portion AS c, r.fiber_portion AS fiber, r.usda_recalculated,
           (SELECT json_agg(json_build_array(ri.name, ri.quantity, ri.unit, ri.grams_per_portion,
                                             i.code, ri.to_taste, ri.original_text,
                                             to_jsonb(ri)->'edible_grams_per_portion') ORDER BY ri.position)
            FROM recipe_ingredient ri LEFT JOIN ingredient i ON ri.ingredient_id = i.id
            WHERE ri.recipe_id = r.id) AS items,
           (SELECT array_agg(tag_code ORDER BY tag_code) FROM recipe_tag WHERE recipe_id = r.id) AS tags,
           (SELECT array_agg(allergen ORDER BY allergen) FROM recipe_allergen WHERE recipe_id = r.id) AS allergens
    FROM recipe r JOIN recipe_i18n t ON t.recipe_id = r.id AND t.locale = 'ru'
    ORDER BY r.id
) s;
COMMIT;
