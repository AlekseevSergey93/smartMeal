-- REPARSE drops stale translations. Verify the source texts that have translations before any writes.
SELECT count(*), md5(string_agg(md5(ru::text), '' ORDER BY recipe_id))
FROM recipe_i18n ru WHERE locale = 'ru' AND EXISTS (
    SELECT FROM recipe_i18n t WHERE t.recipe_id = ru.recipe_id AND t.locale <> 'ru'
);
SELECT count(*), md5(string_agg(md5(ru::text), '' ORDER BY step_id))
FROM recipe_step_i18n ru WHERE locale = 'ru' AND EXISTS (
    SELECT FROM recipe_step_i18n t WHERE t.step_id = ru.step_id AND t.locale <> 'ru'
);
