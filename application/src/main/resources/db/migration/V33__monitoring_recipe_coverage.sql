-- Only aggregate counts are visible to the Grafana role. Zero purchases do not imply a matched SKU.
CREATE VIEW monitoring.recipe_coverage AS
WITH purchases AS (
    SELECT DISTINCT ri.recipe_id
    FROM recipe_ingredient ri LEFT JOIN ingredient i ON ri.ingredient_id = i.id
    WHERE NOT coalesce(i.is_staple, false)
)
SELECT r.meal_category,
       (r.meal_category IN ('BREAKFAST', 'SOUP', 'MAIN', 'SALAD', 'SNACK', 'DESSERT')
        AND r.kcal_portion > 0 AND r.protein_portion IS NOT NULL
        AND r.fat_portion IS NOT NULL AND r.carbs_portion IS NOT NULL) IS TRUE AS standalone,
       count(*) AS total,
       count(*) FILTER (WHERE p.recipe_id IS NULL) AS no_purchases,
       count(*) FILTER (WHERE p.recipe_id IS NOT NULL AND r.availability_score = 1) AS fully_matched,
       count(*) FILTER (WHERE p.recipe_id IS NOT NULL AND r.availability_score BETWEEN 0.001 AND 0.999) AS partial,
       count(*) FILTER (WHERE p.recipe_id IS NOT NULL AND r.availability_score = 0) AS unmatched,
       count(*) FILTER (WHERE p.recipe_id IS NOT NULL AND r.availability_score IS NULL) AS unknown
FROM recipe r LEFT JOIN purchases p ON p.recipe_id = r.id
WHERE r.status = 'ACTIVE' AND r.duplicate_of IS NULL
GROUP BY 1, 2;
