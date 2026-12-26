-- Sources and reviewed names in docs/ingredient-dictionary.md. REPARSE retains the original recipe text.
CREATE TEMP TABLE reviewed_variant (
    code TEXT PRIMARY KEY, parent TEXT NOT NULL, name_ru TEXT NOT NULL, name_en TEXT NOT NULL,
    density NUMERIC, fdc_id TEXT, kcal NUMERIC, protein NUMERIC, fat NUMERIC, carbs NUMERIC
) ON COMMIT DROP;

INSERT INTO reviewed_variant VALUES
    ('cream_22', 'cream', 'Сливки 22%', 'Cream 22%', 1, NULL, 222, 2.3, 22, 3.8),
    ('cream_23', 'cream', 'Сливки 23%', 'Cream 23%', 1, NULL, 232, 2.5, 23, 3.7),
    ('ghee', 'butter', 'Топлёное масло', 'Ghee', 0.854, '173412', 876, 0.28, 99.48, 0),
    ('hot_smoked_pink_salmon', 'salmon', 'Горбуша горячего копчения', 'Hot smoked pink salmon',
     NULL, NULL, 164.6, 22, 8, 0);

INSERT INTO ingredient (id, code, category, base_unit, diet, density_g_per_ml, nutrient_source, fdc_id,
                        kcal_100, protein_100, fat_100, carbs_100, fiber_100, sugar_100, salt_100)
SELECT gen_random_uuid(), v.code, p.category, p.base_unit, p.diet, v.density,
       CASE WHEN v.fdc_id IS NULL THEN 'MANUAL' ELSE 'FDC' END, v.fdc_id,
       v.kcal, v.protein, v.fat, v.carbs, 0,
       CASE WHEN v.code = 'ghee' THEN 0 END, CASE WHEN v.code = 'ghee' THEN 0.005 END
FROM reviewed_variant v JOIN ingredient p ON p.code = v.parent;

INSERT INTO ingredient_i18n (ingredient_id, locale, name)
SELECT i.id, n.locale, n.name FROM reviewed_variant v JOIN ingredient i USING (code)
CROSS JOIN LATERAL (VALUES ('ru', v.name_ru), ('en', v.name_en)) n(locale, name);

DELETE FROM ingredient_alias a USING ingredient i
WHERE a.ingredient_id = i.id AND (
    (i.code = 'butter' AND ((a.locale = 'ru' AND a.alias IN ('топленое масло', 'гхи'))
                        OR (a.locale = 'en' AND a.alias = 'ghee')))
 OR (i.code = 'salmon' AND a.locale = 'ru' AND a.alias = 'горбуша горячего копчения'));

INSERT INTO ingredient_alias (ingredient_id, locale, alias)
SELECT i.id, a.locale, a.alias FROM (VALUES
    ('cream_22', 'ru', 'сливки 22%-ные'), ('cream_22', 'en', '22% cream'),
    ('cream_23', 'ru', 'сливки 23%-ные'), ('cream_23', 'en', '23% cream'),
    ('ghee', 'ru', 'гхи'), ('ghee', 'en', 'clarified butter'),
    ('hot_smoked_pink_salmon', 'ru', 'горубша горячего копчения')
) a(code, locale, alias) JOIN ingredient i USING (code);

-- USDA SR Legacy, Butter oil, anhydrous. Use the measured spoon before the rounded density.
INSERT INTO ingredient_unit_weight (ingredient_id, unit, grams)
SELECT id, 'TBSP', 12.8 FROM ingredient WHERE code = 'ghee';

INSERT INTO ingredient_allergen (ingredient_id, allergen)
SELECT i.id, a.allergen FROM reviewed_variant v JOIN ingredient i USING (code)
JOIN ingredient p ON p.code = v.parent JOIN ingredient_allergen a ON a.ingredient_id = p.id;

INSERT INTO user_excluded_ingredient (user_id, ingredient_id)
SELECT e.user_id, i.id FROM reviewed_variant v JOIN ingredient i USING (code)
JOIN ingredient p ON p.code = v.parent JOIN user_excluded_ingredient e ON e.ingredient_id = p.id;

-- Reviewed lines previously covered by the canned tuna exclusion now use the existing fresh tuna code.
INSERT INTO user_excluded_ingredient (user_id, ingredient_id)
SELECT e.user_id, fresh.id FROM user_excluded_ingredient e
JOIN ingredient canned ON canned.id = e.ingredient_id AND canned.code = 'tuna_canned'
JOIN ingredient fresh ON fresh.code = 'tuna'
ON CONFLICT DO NOTHING;
