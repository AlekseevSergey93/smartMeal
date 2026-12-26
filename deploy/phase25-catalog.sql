-- Stable across restores. Recipe and ingredient IDs are used only where they are stable in the VDS snapshot.
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout = '2min';
SELECT 'recipes', count(*), encode(sha256(convert_to(string_agg(md5(ROW(
    id, status, duplicate_of, meal_category, servings, source_kcal, kcal_portion,
    protein_portion, fat_portion, carbs_portion, fiber_portion, usda_recalculated
)::text), '' ORDER BY id), 'UTF8')), 'hex') FROM recipe;
SELECT 'ingredients', count(*), encode(sha256(convert_to(string_agg(md5(ROW(
    recipe_id, position, code, name, quantity, unit, grams_per_portion, to_taste, original_text
)::text), '' ORDER BY recipe_id, position), 'UTF8')), 'hex')
FROM recipe_ingredient r LEFT JOIN ingredient i ON i.id = r.ingredient_id;
SELECT 'yields', count(*), coalesce(encode(sha256(convert_to(string_agg(md5(ROW(
    recipe_id, position, edible_grams_per_portion
)::text), '' ORDER BY recipe_id, position), 'UTF8')), 'hex'), '-')
FROM recipe_ingredient WHERE edible_grams_per_portion IS NOT NULL;
SELECT 'allergens', count(*), encode(sha256(convert_to(string_agg(md5(ROW(
    recipe_id, allergen
)::text), '' ORDER BY recipe_id, allergen COLLATE "C"), 'UTF8')), 'hex') FROM recipe_allergen;
SELECT 'tags', count(*), encode(sha256(convert_to(string_agg(md5(ROW(
    recipe_id, tag_code
)::text), '' ORDER BY recipe_id, tag_code COLLATE "C"), 'UTF8')), 'hex') FROM recipe_tag;
COMMIT;
