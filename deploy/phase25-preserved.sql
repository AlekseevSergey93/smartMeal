-- Compare the running database with itself. Current images, translations and plans can differ from rehearsal.
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL TIME ZONE 'UTC';
SET LOCAL statement_timeout = '2min';
SELECT 'translations', count(*), md5(string_agg(md5(t::text), '' ORDER BY recipe_id, locale))
FROM recipe_i18n t WHERE locale <> 'ru';
SELECT 'step translations', count(*), md5(string_agg(md5(t::text), '' ORDER BY step_id, locale))
FROM recipe_step_i18n t WHERE locale <> 'ru';
SELECT 'images', count(*), md5(string_agg(md5(ROW(id, image_path, source_image_url)::text), '' ORDER BY id))
FROM recipe;
SELECT 'steps', count(*), md5(string_agg(md5(t::text), '' ORDER BY id)) FROM recipe_step t;
SELECT 'plans', count(*), md5(string_agg(md5(t::text), '' ORDER BY id)) FROM meal_plan t;
SELECT 'variants', count(*), md5(string_agg(md5(t::text), '' ORDER BY id)) FROM meal_plan_variant t;
SELECT 'meals', count(*), md5(string_agg(md5(t::text), '' ORDER BY id)) FROM planned_meal t;
SELECT 'lists', count(*), md5(string_agg(md5(t::text), '' ORDER BY id)) FROM shopping_list t;
SELECT 'items', count(*), md5(string_agg(md5(t::text), '' ORDER BY id)) FROM shopping_item t;
COMMIT;
