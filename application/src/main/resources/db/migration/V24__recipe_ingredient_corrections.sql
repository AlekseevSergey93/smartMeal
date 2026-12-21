-- Corrections verified against USDA SR Legacy and manufacturer labels, see docs/ingredient-dictionary.md.
-- Keep the existing IDs. REPARSE will match the original recipe lines against the new dictionary.
CREATE TEMP TABLE split_ingredient (
    code TEXT PRIMARY KEY, previous_code TEXT NOT NULL, category TEXT NOT NULL, base_unit TEXT NOT NULL,
    gpp NUMERIC, density NUMERIC, diet TEXT NOT NULL, allergen TEXT,
    name_ru TEXT NOT NULL, name_en TEXT NOT NULL, aliases_ru TEXT, aliases_en TEXT
) ON COMMIT DROP;

INSERT INTO split_ingredient VALUES
('quail_egg', 'egg', 'OTHER', 'PCS', 9, 1.030, 'VEGETARIAN', 'EGGS',
 'Перепелиное яйцо', 'Quail egg', 'перепелиные яйца', 'quail eggs'),
('cherry_tomato', 'tomato', 'VEGETABLE', 'G', 17, 0.621, 'VEGAN', NULL,
 'Помидоры черри', 'Cherry tomatoes', 'помидор черри|томаты черри|томат черри', 'cherry tomato|grape tomatoes'),
('ricotta', 'cream_cheese', 'DAIRY', 'G', NULL, 1.025, 'VEGETARIAN', 'LACTOSE',
 'Сыр рикотта', 'Ricotta', 'рикотта', 'ricotta cheese'),
('cream_10', 'cream', 'DAIRY', 'ML', NULL, 1.000, 'VEGETARIAN', 'LACTOSE',
 'Сливки 10%', 'Cream 10%', 'сливки 10%-ные', '10% cream'),
('cream_20', 'cream', 'DAIRY', 'ML', NULL, 1.000, 'VEGETARIAN', 'LACTOSE',
 'Сливки 20%', 'Cream 20%', 'сливки 20%-ные', '20% cream'),
('jelly_mix', 'gelatin', 'OTHER', 'G', NULL, 0.700, 'NON_VEGETARIAN', NULL,
 'Смесь для желе', 'Gelatin dessert mix', 'желе|желе для торта', 'jelly mix'),
('chicken_drumstick', 'chicken', 'MEAT', 'G', 73, NULL, 'NON_VEGETARIAN', NULL,
 'Куриная голень', 'Chicken drumstick', 'куриные голени|куриные ножки|куриная ножка', 'chicken drumsticks'),
('chicken_leg', 'chicken', 'MEAT', 'G', 167, NULL, 'NON_VEGETARIAN', NULL,
 'Куриный окорочок', 'Chicken leg', 'куриные окорочка', 'chicken legs'),
('chicken_wing', 'chicken', 'MEAT', 'G', 49, NULL, 'NON_VEGETARIAN', NULL,
 'Куриное крыло', 'Chicken wing', 'куриные крылья|куриные крылышки', 'chicken wings'),
('minced_lamb', 'lamb', 'MEAT', 'G', NULL, NULL, 'NON_VEGETARIAN', NULL,
 'Бараний фарш', 'Ground lamb', 'фарш из баранины|фарш из ягненка', 'minced lamb'),
('minced_veal', 'minced_beef', 'MEAT', 'G', NULL, NULL, 'NON_VEGETARIAN', NULL,
 'Телячий фарш', 'Ground veal', 'фарш из телятины', 'minced veal'),
('minced_chicken', 'chicken_breast', 'MEAT', 'G', NULL, NULL, 'NON_VEGETARIAN', NULL,
 'Куриный фарш', 'Ground chicken', 'фарш из курицы', 'minced chicken'),
('minced_turkey', 'turkey', 'MEAT', 'G', NULL, NULL, 'NON_VEGETARIAN', NULL,
 'Фарш из индейки', 'Ground turkey', 'фарш индейки|индюшачий фарш', 'minced turkey');

INSERT INTO ingredient (id, code, category, base_unit, grams_per_piece, density_g_per_ml, diet)
SELECT gen_random_uuid(), code, category, base_unit, gpp, density, diet FROM split_ingredient;

INSERT INTO ingredient_i18n (ingredient_id, locale, name)
SELECT i.id, n.locale, n.name
FROM split_ingredient s JOIN ingredient i USING (code)
CROSS JOIN LATERAL (VALUES ('ru', s.name_ru), ('en', s.name_en)) n(locale, name);

INSERT INTO ingredient_allergen (ingredient_id, allergen)
SELECT i.id, s.allergen FROM split_ingredient s JOIN ingredient i USING (code)
WHERE s.allergen IS NOT NULL;

-- Only move the named aliases of the original ingredient, including terms now used as display names.
DELETE FROM ingredient_alias a USING split_ingredient s, ingredient i
WHERE a.ingredient_id = i.id AND i.code = s.previous_code AND
    ((a.locale = 'ru' AND a.alias = ANY(string_to_array(lower(s.name_ru) || '|' || s.aliases_ru, '|')))
  OR (a.locale = 'en' AND a.alias = ANY(string_to_array(lower(s.name_en) || '|' || s.aliases_en, '|'))));

INSERT INTO ingredient_alias (ingredient_id, locale, alias)
SELECT i.id, t.locale, alias
FROM split_ingredient s JOIN ingredient i USING (code)
CROSS JOIN LATERAL (VALUES ('ru', s.aliases_ru), ('en', s.aliases_en)) t(locale, aliases)
CROSS JOIN LATERAL unnest(string_to_array(t.aliases, '|')) AS alias;

-- A specific fish or meat takes precedence over the generic term «фарш».
INSERT INTO ingredient_alias (ingredient_id, locale, alias)
SELECT i.id, 'ru', t.alias FROM (VALUES
    ('white_fish', 'фарш из трески'), ('white_fish', 'фарш палтуса'), ('white_fish', 'фарш из судака'),
    ('rabbit', 'кроличий фарш'), ('rabbit', 'фарш из кролика'), ('duck', 'утиный фарш'),
    ('bell_pepper', 'перец черри'),
    -- Equal-length matches found by running the same names in both dictionary orders.
    ('jelly_mix', 'желе из киви'), ('jam', 'чатни из манго'), ('jam', 'джем из чили'),
    ('fennel', 'корень фенхеля'), ('ground_spices', 'корень куркумы'),
    ('ground_spices', 'смесь специй для аджики'), ('almonds', 'кешью-паста'),
    ('breadcrumbs', 'сухарики со вкусом чеснока'), ('breadcrumbs', 'сухарики со вкусом томата'),
    ('breadcrumbs', 'сухарики со вкусом копченого лосося'),
    ('mixed_vegetables', 'набор тайских овощей том-кха'),
    ('caesar_dressing', 'соус сырный цезарь'), ('soy_sauce', 'острый соевый соус'),
    ('soy_sauce', 'соус из желтой фасоли')
) t(code, alias) JOIN ingredient i USING (code)
ON CONFLICT DO NOTHING;

-- Preserve exclusions when the new ingredient is a more specific form of an excluded food.
INSERT INTO user_excluded_ingredient (user_id, ingredient_id)
SELECT e.user_id, child.id FROM user_excluded_ingredient e
JOIN ingredient parent ON parent.id = e.ingredient_id
JOIN split_ingredient s ON s.previous_code = parent.code
JOIN ingredient child ON child.code = s.code
ON CONFLICT DO NOTHING;

-- kcal, protein, fat, carbs, fibre, sugars and salt per 100 g. Salt = sodium (mg) * 0.0025.
-- A NULL FDC ID denotes a label. Leave nutrients absent from the label unspecified.
WITH verified (code, wrong_id, fdc_id, kcal, protein, fat, carbs, fiber, sugar, salt) AS (VALUES
    ('minced_beef', '174493', '171796', 215, 18.59, 15.00,  0.00, 0.0,  0.00, 0.165),
    ('sweet_potato','168016', '168482',  86,  1.57,  0.05, 20.12, 3.0,  4.18, 0.138),
    ('tomato_paste','170054', '170459',  82,  4.32,  0.47, 18.91, 4.1, 12.18, 0.148),
    ('gelatin',     '168775', '169599', 335, 85.60,  0.10,  0.00, 0.0,  0.00, 0.490),
    ('halloumi',    '169081', NULL,     325, 23.00, 25.00,  2.00, 0.0,  1.00, 3.000),
    ('quail_egg',       NULL, '172191', 158, 13.05, 11.09,  0.41, 0.0,  0.40, 0.353),
    ('cherry_tomato',   NULL, '170457',  18,  0.88,  0.20,  3.89, 1.2,  2.63, 0.013),
    ('ricotta',         NULL, '170851', 150,  7.54, 10.18,  7.27, 0.0,  0.27, 0.275),
    ('cream_10',        NULL, NULL,     118,  2.60, 10.00,  4.40, 0.0,  NULL,  NULL),
    ('cream_20',        NULL, NULL,     203,  2.50, 20.00,  3.30, 0.0,  NULL,  NULL),
    ('jelly_mix',       NULL, '168775', 381,  7.80,  0.00, 90.50, 0.0, 86.04, 1.165),
    ('chicken_drumstick',NULL,'172373', 161, 18.08,  9.20,  0.11, 0.0,  0.00, 0.265),
    ('chicken_leg',     NULL, '172378', 214, 16.37, 15.95,  0.17, 0.0,  0.00, 0.210),
    ('chicken_wing',    NULL, '172390', 191, 17.52, 12.85,  0.00, 0.0,  0.00, 0.210),
    ('minced_lamb',     NULL, '174370', 282, 16.56, 23.41,  0.00, 0.0,  0.00, 0.148),
    ('minced_veal',     NULL, '175290', 197, 18.58, 13.06,  0.00, 0.0,  0.00, 0.258),
    ('minced_chicken',  NULL, '171116', 143, 17.44,  8.10,  0.04, 0.0,  0.00, 0.150),
    ('minced_turkey',   NULL, '171505', 148, 19.66,  7.66,  0.00, 0.0,  0.00, 0.145)
)
UPDATE ingredient i
SET fdc_id = v.fdc_id, nutrient_source = CASE WHEN v.fdc_id IS NULL THEN 'MANUAL' ELSE 'FDC' END,
    kcal_100 = v.kcal, protein_100 = v.protein, fat_100 = v.fat, carbs_100 = v.carbs,
    fiber_100 = v.fiber, sugar_100 = v.sugar, salt_100 = v.salt, updated_at = now()
FROM verified v
WHERE i.code = v.code AND i.nutrient_source IS DISTINCT FROM 'MANUAL'
  AND (i.fdc_id = v.wrong_id OR (i.fdc_id IS NULL AND i.kcal_100 IS NULL));

-- V22 supplies the manual values. Correct only the reference to Italian dressing (V21 used coconut oil).
UPDATE ingredient SET fdc_id = '171019', updated_at = now()
WHERE code = 'salad_dressing' AND fdc_id = '171412';

-- Dry gelatin powder weighs 7 g per tablespoon. Keep the existing piece weight for sheets.
UPDATE ingredient SET fdc_query = 'gelatins dry powder unsweetened', updated_at = now()
WHERE code = 'gelatin' AND fdc_id = '169599' AND fdc_query = 'gelatin desserts dry mix';

UPDATE ingredient SET density_g_per_ml = 0.467, updated_at = now()
WHERE code = 'gelatin' AND density_g_per_ml = 0.700;

INSERT INTO ingredient_unit_weight (ingredient_id, unit, grams)
SELECT i.id, w.unit, w.grams FROM (VALUES
    ('gelatin', 'TBSP', 7), ('tomato_paste', 'TBSP', 16), ('jelly_mix', 'PIECE', 2.5)
) w(code, unit, grams) JOIN ingredient i USING (code)
ON CONFLICT DO NOTHING;
