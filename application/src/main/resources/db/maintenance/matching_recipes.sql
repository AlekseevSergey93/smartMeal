-- Optional second input for ProductMatchingPilotTest. No texts, accounts or meal plans.
-- psql -X -qAt -v ON_ERROR_STOP=1 -f matching_recipes.sql > recipes.jsonl
BEGIN READ ONLY;
SELECT json_build_object('id', r.id, 'lines',
         json_agg(json_build_array(i.code, ri.grams_per_portion, ri.to_taste) ORDER BY ri.position)
         FILTER (WHERE ri.recipe_id IS NOT NULL))
FROM recipe r
LEFT JOIN recipe_ingredient ri ON ri.recipe_id = r.id
LEFT JOIN ingredient i ON i.id = ri.ingredient_id
WHERE r.status = 'ACTIVE' AND r.duplicate_of IS NULL
GROUP BY r.id ORDER BY r.id;
COMMIT;
