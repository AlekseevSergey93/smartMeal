-- Only reviewed source lines move. Quantities, edible weights, saved lists and manual SKU decisions stay intact.
-- Sources and proxy foods for nutrition: docs/ingredient-dictionary.md.
CREATE TEMP TABLE shopping_variant (
    code TEXT PRIMARY KEY, parent TEXT NOT NULL, ru TEXT NOT NULL, en TEXT NOT NULL, aliases TEXT,
    fdc TEXT, kcal NUMERIC, protein NUMERIC, fat NUMERIC, carbs NUMERIC, fiber NUMERIC
) ON COMMIT DROP;

INSERT INTO shopping_variant VALUES
    ('mushroom_broth', 'vegetable_broth', 'Грибной бульон', 'Mushroom broth', 'Грибной бульон Campbell''s', '1748348', 4.0, 0.42, 0.0, 0.42, 0.0),
    ('fish_broth', 'fish_bones', 'Рыбный бульон', 'Fish stock', NULL, '172885', 16.0, 2.26, 0.81, 0.0, 0.0),
    ('harissa', 'adjika', 'Харисса', 'Harissa', NULL, '464429', 83.0, 0.0, 5.0, 6.67, 3.3),
    ('green_adjika', 'adjika', 'Зелёная острая аджика', 'Green adjika', 'Зеленая аджика', NULL, 27, 2.65, 0.13, 3.93, NULL),
    ('megrelian_adjika', 'adjika', 'Мегрельская аджика', 'Megrelian adjika', NULL, NULL, 26, 0, 0, 7, NULL),
    ('italian_dressing', 'salad_dressing', 'Итальянская салатная заправка', 'Italian dressing', NULL, '171019', 240.0, 0.41, 21.12, 12.12, 0.0),
    ('french_dressing', 'salad_dressing', 'Французская салатная заправка', 'French dressing', NULL, '171414', 419.0, 0.87, 39.07, 18.79, 2.4),
    ('greek_dressing', 'salad_dressing', 'Греческая салатная заправка', 'Greek dressing', NULL, '387797', 433.0, 0.0, 46.67, 6.67, 0.8),
    ('dill_dressing', 'salad_dressing', 'Укропный дрессинг', 'Dill dressing', NULL, '497636', 467.0, 0.0, 46.67, 13.33, 0.0),
    ('vinaigrette', 'salad_dressing', 'Соус «Винегрет»', 'Vinaigrette dressing', NULL, '171417', 449.0, 0.0, 50.1, 2.5, 0.0),
    ('raspberry_vinaigrette', 'salad_dressing', 'Малиновый соус «Винегрет»', 'Raspberry vinaigrette', NULL, '1106575', 156.0, 0.0, 9.38, 18.75, 0.0),
    ('herb_dressing', 'salad_dressing', 'Салатная заправка «Пряные травы» IDEAL', 'Herb salad dressing', NULL, '582920', 500.0, 0.0, 56.25, 6.25, 0.0),
    ('garlic_dressing', 'salad_dressing', 'Салатная заправка «Ароматный чеснок» IDEAL', 'Garlic salad dressing', NULL, '2532692', 83.0, 0.0, 6.67, 6.67, 0.0),
    ('savoiardi', 'cookies', 'Печенье савоярди', 'Savoiardi', 'Савоярди', '357904', 364.0, 9.09, 3.03, 75.76, 3.0),
    ('sponge_biscuits', 'cookies', 'Бисквитное печенье', 'Sponge biscuits', NULL, '357492', 367.0, 10.0, 3.33, 76.67, 3.3),
    ('chocolate_sponge_biscuits', 'cookies', 'Бисквитное печенье в шоколаде', 'Chocolate coated sponge biscuits', NULL, NULL, 496, 7.5, 21, 67, 2.1),
    ('oreo', 'cookies', 'Печенье Oreo', 'Oreo cookies', NULL, '172718', 464.0, 5.21, 19.14, 71.0, 2.9),
    ('biscoff', 'cookies', 'Печенье Biscoff', 'Biscoff biscuits', NULL, '392778', 484.0, 6.45, 19.35, 74.19, 0.0),
    ('yubileynoe', 'cookies', 'Печенье «Юбилейное»', 'Yubileynoe biscuits', NULL, NULL, 463, 7.5, 18.5, 67, NULL),
    ('baked_milk_biscuits', 'cookies', 'Печенье «Топлёное молоко»', 'Baked milk biscuits', NULL, NULL, 430, 8, 14, 65, NULL),
    ('shortbread', 'cookies', 'Песочное печенье', 'Shortbread', 'Песочные крошки|Песочное печенье sablé|Песочное печенье со сливочным маслом', '174967', 514.0, 5.37, 26.22, 63.78, 1.3),
    ('butter_cookies', 'cookies', 'Сливочное печенье', 'Butter cookies', 'Печенье сдобное', '174950', 467.0, 6.1, 18.8, 68.9, 0.8),
    ('almond_cookies', 'cookies', 'Миндальное печенье', 'Almond cookies', NULL, '391997', 533.0, 6.67, 26.67, 63.33, 0.0),
    ('amaretti', 'cookies', 'Амаретти', 'Amaretti', NULL, '1126984', 433.0, 6.67, 6.67, 83.33, 0.0),
    ('chocolate_cookies', 'cookies', 'Шоколадное печенье', 'Chocolate cookies', NULL, '387373', 448.0, 3.45, 17.24, 68.97, 3.4),
    ('oat_cookies', 'cookies', 'Овсяное печенье', 'Oatmeal cookies', NULL, '172725', 450.0, 6.2, 18.1, 68.7, 2.8),
    ('ginger_cookies', 'cookies', 'Имбирное печенье', 'Gingersnaps', NULL, '174956', 416.0, 5.6, 9.8, 76.9, 2.2),
    ('gingerbread', 'cookies', 'Пряники', 'Gingerbread cookies', 'Имбирный пряник', '1134074', 450.0, 5.0, 17.5, 70.0, 0.0),
    ('tula_gingerbread', 'cookies', 'Тульские пряники', 'Tula gingerbread', NULL, NULL, 349, 6, 6.1, 69.9, NULL),
    ('chocolate_gingerbread', 'cookies', 'Шоколадные пряники', 'Chocolate gingerbread', NULL, '1162154', 414.0, 10.34, 17.24, 58.62, 3.4),
    ('wholemeal_biscuits', 'cookies', 'Печенье из муки грубого помола', 'Wholemeal biscuits', NULL, NULL, 497, 7.1, 23, 64, 3),
    ('wafer_sheets', 'cookies', 'Вафельные коржи', 'Wafer sheets', NULL, NULL, 420, 10.3, 9.1, 71.9, 4.5),
    ('cocoa_wafer_sheets', 'cookies', 'Шоколадные вафельные коржи', 'Cocoa wafer sheets', NULL, NULL, 417, 11, 9.4, 69.3, 5.8),
    ('honey_cake_layers', 'cookies', 'Медовые коржи', 'Honey cake layers', NULL, NULL, 390, 7, 8.5, 72, NULL),
    ('wafers', 'cookies', 'Вафли', 'Wafers', NULL, '172736', 502.0, 3.84, 23.24, 70.64, 1.6),
    ('vanilla_wafers', 'cookies', 'Ванильные вафли', 'Vanilla wafers', 'Измельченные ванильные вафли', '174974', 455.0, 4.9, 16.41, 72.6, 1.6),
    ('chocolate_wafers', 'cookies', 'Шоколадные вафли', 'Chocolate wafers', NULL, '172714', 433.0, 6.6, 14.2, 72.7, 3.4),
    ('gluten_free_cookies', 'cookies', 'Безглютеновое печенье', 'Gluten free cookies', 'Печенье безглютеновое', '167593', 487.0, 2.19, 18.79, 77.34, 0.0),
    ('buckwheat_cookies', 'cookies', 'Гречневое печенье', 'Buckwheat cookies', NULL, NULL, 516, 7, 26.5, 61.3, NULL),
    ('rice_cookies', 'cookies', 'Рисовое печенье', 'Rice cookies', NULL, NULL, 350, 3, 2, 80, NULL);

CREATE TEMP TABLE variant_name ON COMMIT DROP AS
SELECT v.code, p.id AS parent_id, replace(lower(n.name), 'ё', 'е') AS name
FROM shopping_variant v JOIN ingredient p ON p.code = v.parent
CROSS JOIN LATERAL unnest(string_to_array(concat_ws('|', v.ru, v.aliases), '|')) n(name);
ALTER TABLE variant_name ADD PRIMARY KEY (parent_id, name);

INSERT INTO ingredient (id, code, category, base_unit, diet, grams_per_piece, density_g_per_ml,
                        nutrient_source, fdc_id, kcal_100, protein_100, fat_100, carbs_100, fiber_100)
SELECT gen_random_uuid(), v.code, p.category, p.base_unit, p.diet, p.grams_per_piece, p.density_g_per_ml,
       CASE WHEN v.fdc IS NULL THEN 'MANUAL' ELSE 'FDC' END, v.fdc, v.kcal, v.protein, v.fat, v.carbs, v.fiber
FROM shopping_variant v JOIN ingredient p ON p.code = v.parent;

INSERT INTO ingredient_i18n (ingredient_id, locale, name)
SELECT i.id, n.locale, n.name FROM shopping_variant v JOIN ingredient i USING (code)
CROSS JOIN LATERAL (VALUES ('ru', v.ru), ('en', v.en)) n(locale, name);

DELETE FROM ingredient_alias a USING variant_name n
WHERE a.ingredient_id = n.parent_id AND a.locale = 'ru' AND replace(lower(a.alias), 'ё', 'е') = n.name;

DELETE FROM ingredient_alias a USING ingredient p
WHERE a.ingredient_id = p.id AND a.locale = 'en' AND (
    (p.code = 'cookies' AND a.alias = 'shortbread')
 OR (p.code = 'salad_dressing' AND a.alias IN ('italian dressing', 'vinaigrette')));

INSERT INTO ingredient_alias (ingredient_id, locale, alias)
SELECT i.id, 'ru', lower(a.alias) FROM shopping_variant v JOIN ingredient i USING (code)
CROSS JOIN LATERAL unnest(string_to_array(v.aliases, '|')) a(alias)
UNION ALL
SELECT i.id, 'en', a.alias FROM (VALUES
    ('fish_broth', 'fish broth'), ('mushroom_broth', 'mushroom stock'), ('vinaigrette', 'vinaigrette'),
    ('savoiardi', 'lady fingers'), ('oat_cookies', 'oat cookies'), ('harissa', 'harissa paste')
) a(code, alias) JOIN ingredient i USING (code);

INSERT INTO ingredient_unit_weight (ingredient_id, unit, grams)
SELECT i.id, w.unit, w.grams FROM shopping_variant v JOIN ingredient i USING (code)
JOIN ingredient p ON p.code = v.parent JOIN ingredient_unit_weight w ON w.ingredient_id = p.id;

INSERT INTO user_excluded_ingredient (user_id, ingredient_id)
SELECT e.user_id, i.id FROM shopping_variant v JOIN ingredient i USING (code)
JOIN ingredient p ON p.code = v.parent JOIN user_excluded_ingredient e ON e.ingredient_id = p.id;

INSERT INTO ingredient_allergen (ingredient_id, allergen)
SELECT i.id, a.allergen FROM shopping_variant v JOIN ingredient i USING (code)
JOIN ingredient p ON p.code = v.parent JOIN ingredient_allergen a ON a.ingredient_id = p.id
WHERE NOT (v.code = 'gluten_free_cookies' AND a.allergen = 'GLUTEN');

INSERT INTO ingredient_allergen (ingredient_id, allergen)
SELECT i.id, a.allergen FROM (VALUES
    ('almond_cookies', 'NUTS'), ('amaretti', 'NUTS'), ('green_adjika', 'CELERY'),
    ('chocolate_sponge_biscuits', 'SOY'), ('yubileynoe', 'SOY'), ('oreo', 'SOY'),
    ('biscoff', 'SOY'), ('vegetable_broth', 'CELERY')
) a(code, allergen) JOIN ingredient i USING (code)
ON CONFLICT DO NOTHING;

-- Refresh nutrition, tags, allergens and status with the same Java rules as import, once on startup.
CREATE TABLE recipe_recalculation (
    recipe_id UUID PRIMARY KEY REFERENCES recipe (id) ON DELETE CASCADE
);

WITH changed AS (
    UPDATE recipe_ingredient ri SET ingredient_id = i.id
    FROM variant_name n JOIN ingredient i USING (code)
    WHERE ri.ingredient_id = n.parent_id AND replace(lower(trim(ri.name)), 'ё', 'е') = n.name
    RETURNING ri.recipe_id
)
INSERT INTO recipe_recalculation
SELECT recipe_id FROM changed
UNION
SELECT ri.recipe_id FROM recipe_ingredient ri JOIN ingredient i ON ri.ingredient_id = i.id
WHERE i.code = 'vegetable_broth';

UPDATE recipe SET availability_score = NULL WHERE id IN (SELECT recipe_id FROM recipe_recalculation);
