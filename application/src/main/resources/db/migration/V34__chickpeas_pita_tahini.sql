-- Recipe measures and label/FDC references are documented in docs/ingredient-dictionary.md.
CREATE TEMP TABLE pulse_variant (
    code TEXT PRIMARY KEY, parent TEXT NOT NULL, ru TEXT NOT NULL, en TEXT NOT NULL, density NUMERIC,
    fdc TEXT, kcal NUMERIC, protein NUMERIC, fat NUMERIC, carbs NUMERIC, fiber NUMERIC
) ON COMMIT DROP;

INSERT INTO pulse_variant VALUES
    ('chickpeas_dry', 'chickpeas', 'Сухой нут', 'Dried chickpeas', 0.833, '173756', 378, 20.47, 6.04, 62.95, 12.2),
    ('chickpeas_canned', 'chickpeas', 'Консервированный нут', 'Canned chickpeas', 0.800, '173800', 139, 7.05, 2.77, 22.53, 6.4),
    ('chickpeas_cooked', 'chickpeas', 'Варёный нут', 'Cooked chickpeas', 0.683, '173757', 164, 8.86, 2.59, 27.42, 7.6),
    ('chickpea_puree', 'chickpeas', 'Пюре из нута', 'Chickpea puree', NULL, '173757', 164, 8.86, 2.59, 27.42, 7.6),
    ('chickpea_sprouts', 'chickpeas', 'Проростки гороха нут', 'Chickpea sprouts', NULL, NULL, 116, 7.36, 1.1, 21, NULL),
    ('brown_chickpeas', 'chickpeas', 'Коричневый нут', 'Brown chickpeas', NULL, NULL, 320, 21, 5, 54, NULL),
    ('chickpea_flour', 'gluten_free_flour', 'Нутовая мука', 'Chickpea flour', 0.383, '174288', 387, 22.39, 6.69, 57.82, 10.8),
    ('pita', 'bread', 'Пита', 'Pita bread', NULL, '172816', 275, 9.1, 1.2, 55.7, 2.2),
    ('tahini', 'sesame', 'Тахини', 'Tahini', 1.000, '170189', 595, 17, 53.76, 21.19, 9.3);

INSERT INTO ingredient (id, code, category, base_unit, diet, density_g_per_ml,
                        nutrient_source, fdc_id, kcal_100, protein_100, fat_100, carbs_100, fiber_100)
SELECT gen_random_uuid(), v.code, CASE WHEN v.code = 'tahini' THEN 'OTHER' ELSE p.category END,
       'G', p.diet, v.density, CASE WHEN v.fdc IS NULL THEN 'MANUAL' ELSE 'FDC' END,
       v.fdc, v.kcal, v.protein, v.fat, v.carbs, v.fiber
FROM pulse_variant v JOIN ingredient p ON p.code = v.parent;

INSERT INTO ingredient_i18n (ingredient_id, locale, name)
SELECT i.id, n.locale, n.name FROM pulse_variant v JOIN ingredient i USING (code)
CROSS JOIN LATERAL (VALUES ('ru', v.ru), ('en', v.en)) n(locale, name);

DELETE FROM ingredient_alias a USING ingredient p WHERE a.ingredient_id = p.id AND (
       (p.code = 'sesame' AND a.alias IN ('тахини', 'кунжутная паста', 'tahini'))
    OR (p.code = 'bread' AND a.alias IN ('пита', 'pita bread'))
    OR (p.code = 'chickpeas' AND a.alias = 'консервированный нут')
    OR (p.code = 'gluten_free_flour' AND a.alias = 'нутовая мука'));

INSERT INTO ingredient_alias (ingredient_id, locale, alias)
SELECT i.id, a.locale, a.alias FROM (VALUES
    ('tahini', 'ru', 'кунжутная паста'), ('tahini', 'en', 'sesame paste'),
    ('pita', 'en', 'pitta bread'), ('pita', 'en', 'pita'),
    ('chickpeas_dry', 'ru', 'сушеный нут'), ('chickpeas_dry', 'en', 'dry chickpeas'),
    ('chickpeas_cooked', 'ru', 'отварной нут'), ('chickpeas_cooked', 'en', 'boiled chickpeas'),
    ('chickpea_sprouts', 'ru', 'проростки нута'), ('chickpea_flour', 'ru', 'мука из нута')
) a(code, locale, alias) JOIN ingredient i USING (code);

-- A recipe's piece of bread is not a known weight for all sizes of retail pitas.
INSERT INTO ingredient_unit_weight (ingredient_id, unit, grams)
SELECT i.id, w.unit, w.grams FROM (VALUES ('pita', 'PIECE', 80), ('chickpeas_canned', 'CAN', 240))
    w(code, unit, grams) JOIN ingredient i USING (code);

INSERT INTO user_excluded_ingredient (user_id, ingredient_id)
SELECT e.user_id, i.id FROM pulse_variant v JOIN ingredient i USING (code)
JOIN ingredient p ON p.code = v.parent JOIN user_excluded_ingredient e ON e.ingredient_id = p.id
UNION
SELECT e.user_id, i.id FROM ingredient i JOIN ingredient p ON p.code = 'chickpeas'
JOIN user_excluded_ingredient e ON e.ingredient_id = p.id WHERE i.code = 'chickpea_flour';

INSERT INTO ingredient_allergen (ingredient_id, allergen)
SELECT i.id, a.allergen FROM pulse_variant v JOIN ingredient i USING (code)
JOIN ingredient p ON p.code = v.parent JOIN ingredient_allergen a ON a.ingredient_id = p.id;

-- The runner reads the actual instructions, rebinds the reviewed lines and weighs them with import rules.
-- Do not automatically refill the undecided parent with a canned profile on the next FDC import.
UPDATE ingredient SET nutrient_source = 'MANUAL', fdc_id = NULL, fdc_query = NULL, kcal_100 = NULL,
       protein_100 = NULL, fat_100 = NULL, carbs_100 = NULL, fiber_100 = NULL, sugar_100 = NULL,
       salt_100 = NULL, updated_at = now() WHERE code = 'chickpeas';

INSERT INTO recipe_recalculation (recipe_id)
SELECT DISTINCT ri.recipe_id FROM recipe_ingredient ri JOIN ingredient i ON ri.ingredient_id = i.id
WHERE i.code = 'chickpeas'
   OR (i.code = 'bread' AND lower(ri.name) = 'пита')
   OR (i.code = 'sesame' AND lower(ri.name) IN ('тахини', 'кунжутная паста'))
   OR (i.code = 'gluten_free_flour' AND lower(ri.name) = 'нутовая мука')
ON CONFLICT DO NOTHING;

UPDATE recipe SET availability_score = NULL WHERE id IN (SELECT recipe_id FROM recipe_recalculation);
