-- Weights of recipe units (phase 20, docs/ingredient-dictionary.md).
-- ingredient_unit_weight keeps the weight of one unit specific to an ingredient: a head of garlic, a can of beans,
-- a stalk of celery. It takes precedence over the general conversion (grams_per_piece, density_g_per_ml).

CREATE TABLE ingredient_unit_weight (
    ingredient_id UUID         NOT NULL REFERENCES ingredient (id) ON DELETE CASCADE,
    unit          VARCHAR(16)  NOT NULL,
    grams         NUMERIC(8, 2) NOT NULL CHECK (grams > 0),
    PRIMARY KEY (ingredient_id, unit)
);

-- ---------------------------------------------------------------------------
-- Weights for units of eda.ru recipes that could not be converted to grams (MATCHING_REPORT, 18.12.2026).
-- Values are typical weights of the edible part; where one ingredient covers several forms (juice and zest of a
-- lime, whole duck and duck legs) the most frequent form in recipes wins.
--
-- grams_per_piece is set only where a recipe piece is the piece sold in a store (a head of cabbage, a duck
-- breast): pricing converts PCS products with it. Recipe-only weights (a bay leaf, a cinnamon stick, a can of
-- beans) go to ingredient_unit_weight. Only empty attributes are filled: existing values are never changed.
-- ---------------------------------------------------------------------------
CREATE TEMPORARY TABLE seed_physics (
    code    VARCHAR(64) PRIMARY KEY,
    gpp     NUMERIC(8, 2),
    density NUMERIC(6, 3)
) ON COMMIT DROP;

INSERT INTO seed_physics (code, gpp, density) VALUES
-- vegetables and fruit: one piece as sold; density of chopped, grated or squeezed form
('bean_sprouts',        NULL,  0.400),
('bell_pepper',         NULL,  0.600),
('broccoli',            400,   0.400),
('cabbage',             1000,  0.300),
('cauliflower',         600,   0.450),
('celery',              NULL,  0.450),
('chili_pepper',        NULL,  0.500),
('corn',                200,   0.650),
('edamame',             NULL,  0.650),
('fennel',              NULL,  0.400),
('garlic',              NULL,  0.550),
('ginger',              NULL,  0.400),
('green_beans',         NULL,  0.450),
('green_onion',         NULL,  0.400),
('green_peas',          NULL,  0.600),
('jerusalem_artichoke', 50,    NULL),
('lemongrass',          NULL,  0.300),
('lettuce',             300,   0.200),
('mushrooms',           NULL,  0.300),
('okra',                12,    NULL),
('onion',               NULL,  0.650),
('pickles',             NULL,  0.600),
('pumpkin',             1500,  0.800),
('radish',              NULL,  0.500),
('spinach',             NULL,  0.150),
('tomato',              NULL,  0.600),
('zucchini',            NULL,  1.000),
('apple',               NULL,  1.000),
('avocado',             NULL,  1.000),
('berries',             NULL,  0.600),
('candied_fruit',       NULL,  0.700),
('dried_fruit',         NULL,  0.600),
('grapes',              NULL,  0.600),
('lemon',               NULL,  1.000),
('lime',                NULL,  1.000),
('mango',               NULL,  1.000),
('melon',               1500,  NULL),
('orange',              NULL,  1.000),
('papaya',              500,   NULL),
('peach',               NULL,  1.000),
('pomegranate',         NULL,  0.700),
('watermelon',          5000,  NULL),
-- herbs: chopped fresh leaves
('basil',               NULL,  0.150),
('cilantro',            NULL,  0.150),
('dill',                NULL,  0.100),
('fresh_herbs',         NULL,  0.150),
('mint',                NULL,  0.100),
('parsley',             NULL,  0.250),
('sage',                NULL,  0.150),
('tarragon',            NULL,  0.150),
-- dairy, eggs
('cheese_hard',         NULL,  0.400),
('cottage_cheese',      NULL,  0.950),
('cream_cheese',        NULL,  1.000),
('egg',                 NULL,  1.030),
('egg_white',           NULL,  1.030),
('feta',                NULL,  0.600),
('mozzarella',          125,   NULL),
-- meat, fish: one piece as sold
('beef_tongue',         1200,  NULL),
('chicken_thigh',       150,   NULL),
('crab',                NULL,  0.500),
('duck_breast',         300,   NULL),
('goose',               4000,  NULL),
('mackerel',            350,   NULL),
('rabbit',              1500,  NULL),
-- grains, legumes, other
('beans',               NULL,  0.800),
('chickpeas',           NULL,  0.800),
('dried_mushrooms',     NULL,  0.200),
('olives',              NULL,  0.550),
('shrimp',              NULL,  0.600),
('sorrel',              NULL,  0.400),
('pasta',               NULL,  0.450),
('popcorn',             NULL,  0.040),
('sourdough_starter',   NULL,  1.000),
('sun_dried_tomatoes',  NULL,  0.400),
('tofu',                NULL,  0.900),
('wakame',              NULL,  0.200);

CREATE TEMPORARY TABLE seed_unit_weight (
    code  VARCHAR(64),
    unit  VARCHAR(16),
    grams NUMERIC(8, 2),
    PRIMARY KEY (code, unit)
) ON COMMIT DROP;

INSERT INTO seed_unit_weight (code, unit, grams) VALUES
-- heads and stalks
('garlic',             'HEAD',   45),
('cheese_hard',        'HEAD',   200),
('asparagus',          'STALK',  20),
('basil',              'STALK',  3),
('berries',            'STALK',  5),
('cabbage',            'STALK',  30),
('celery',             'STALK',  40),
('cilantro',           'STALK',  1),
('dill',               'STALK',  2),
('dried_herbs',        'STALK',  1),
('fresh_herbs',        'STALK',  2),
('garlic',             'STALK',  5),
('green_onion',        'STALK',  15),
('lemongrass',         'STALK',  20),
('lettuce',            'STALK',  10),
('mint',               'STALK',  2),
('parsley',            'STALK',  3),
('rhubarb',            'STALK',  50),
('spinach',            'STALK',  30),
('sage',               'STALK',  1),
('tarragon',           'STALK',  1),
-- zest measured by spoons (the juice of the same fruit uses the density)
('lemon',              'TBSP',   6),
('lemon',              'TSP',    2),
('lime',               'TSP',    2),
('mandarin',           'TSP',    2),
('orange',             'TBSP',   6),
('orange',             'TSP',    2),
-- cans and jars: drained weight where the liquid is discarded
('anchovies',          'CAN',    50),
('beans',              'CAN',    240),
('canned_beef',        'CAN',    325),
('canned_fish',        'CAN',    200),
('canned_pineapple',   'CAN',    340),
('capers',             'CAN',    100),
('caviar',             'CAN',    140),
('chickpeas',          'CAN',    240),
('coconut_milk',       'CAN',    400),
('cod_liver',          'CAN',    230),
('condensed_milk',     'CAN',    380),
('corn',               'CAN',    200),
('cottage_cheese',     'CAN',    350),
('crab',               'CAN',    120),
('cream_cheese',       'CAN',    180),
('dry_peas',           'CAN',    240),
('cabbage',            'CAN',    300),
('green_peas',         'CAN',    250),
('honey',              'CAN',    500),
('jam',                'CAN',    350),
('mackerel',           'CAN',    240),
('mango',              'CAN',    250),
('mayonnaise',         'CAN',    250),
('milk',               'CAN',    380),
('mushrooms',          'CAN',    200),
('olives',             'CAN',    150),
('pickles',            'CAN',    350),
('salmon',             'CAN',    200),
('sour_cream',         'CAN',    300),
('tomato',             'CAN',    400),
('tomato_canned',      'CAN',    400),
('tomato_paste',       'CAN',    270),
('tuna_canned',        'CAN',    150),
('yogurt',             'CAN',    150),
-- pieces in recipes that differ from a store piece (bread: lavash, tortilla, bun, baguette; a slice stays 30 g)
('almonds',            'PIECE',  1.5),
('baking_powder',      'PIECE',  10),
('basil',              'PIECE',  0.5),
('beef',               'PIECE',  250),
('berries',            'PIECE',  5),
('black_pepper',       'PIECE',  0.1),
('bread',              'PIECE',  80),
('bread_dough',        'PIECE',  500),
('canned_fish',        'PIECE',  8),
('canned_peaches',     'PIECE',  40),
('canned_pineapple',   'PIECE',  40),
('capers',             'PIECE',  0.5),
('cheese_hard',        'PIECE',  100),
('chicken_liver',      'PIECE',  40),
('chocolate',          'PIECE',  100),
('cilantro',           'PIECE',  30),
('cinnamon',           'PIECE',  3),
('crab',               'PIECE',  150),
('custard',            'PIECE',  40),
('cream_cheese',       'PIECE',  50),
('dill',               'PIECE',  5),
('dried_fruit',        'PIECE',  8),
('dried_herbs',        'PIECE',  0.2),
('dried_mushrooms',    'PIECE',  3),
('duck',               'PIECE',  300),
('eel',                'PIECE',  50),
('filo_pastry',        'PIECE',  20),
('fresh_herbs',        'PIECE',  0.3),
('gelatin',            'PIECE',  2.5),
('grape_leaves',       'PIECE',  3),
('grapes',             'PIECE',  5),
('green_beans',        'PIECE',  5),
('green_peas',         'PIECE',  0.3),
('ground_spices',      'PIECE',  0.1),
('herring',            'PIECE',  250),
('horseradish',        'PIECE',  100),
('ice',                'PIECE',  25),
('ice_cream',          'PIECE',  70),
('kombu',              'PIECE',  10),
('lamb',               'PIECE',  2000),
('minced_beef',        'PIECE',  150),
('mint',               'PIECE',  0.3),
('mushrooms',          'PIECE',  20),
('olives',             'PIECE',  4),
('parsley',            'PIECE',  50),
('pasta',              'PIECE',  20),
('pork',               'PIECE',  300),
('potato_chips',       'PIECE',  2),
('puff_pastry',        'PIECE',  250),
('rhubarb',            'PIECE',  50),
('saffron',            'PIECE',  0.05),
('sage',               'PIECE',  0.5),
('salmon',             'PIECE',  300),
('shrimp',             'PIECE',  30),
('spinach',            'PIECE',  3),
('sponge_cake',        'PIECE',  400),
('sugar',              'PIECE',  5),
('sun_dried_tomatoes', 'PIECE',  6),
('sweetener',          'PIECE',  0.1),
('tarragon',           'PIECE',  0.2),
('tea',                'PIECE',  2),
('tomato_canned',      'PIECE',  50),
('turkey',             'PIECE',  200),
('vanilla',            'PIECE',  3),
('walnuts',            'PIECE',  5),
('white_fish',         'PIECE',  400),
('yogurt',             'PIECE',  125),
-- slices and pieces cut from a larger product
('beef',               'SLICE',  100),
('bread_dough',        'SLICE',  250),
('butter',             'SLICE',  20),
('canned_pineapple',   'SLICE',  40),
('cheese_hard',        'SLICE',  20),
('chocolate',          'SLICE',  5),
('filo_pastry',        'SLICE',  20),
('ice',                'SLICE',  25),
('ice_cream',          'SLICE',  70),
('lard',               'SLICE',  50),
('margarine',          'SLICE',  20),
('mozzarella',         'SLICE',  25),
('pork',               'SLICE',  200),
('puff_pastry',        'SLICE',  250),
('salmon',             'SLICE',  100),
('sugar',              'SLICE',  5),
('sun_dried_tomatoes', 'SLICE',  6),
('tofu',               'SLICE',  100),
('turkey',             'SLICE',  200),
('watermelon',         'SLICE',  300),
('white_fish',         'SLICE',  100);

DO $$
DECLARE
    problem TEXT;
BEGIN
    SELECT string_agg(code, ', ') INTO problem
    FROM (SELECT code FROM seed_physics UNION SELECT code FROM seed_unit_weight) s
    WHERE NOT EXISTS (SELECT 1 FROM ingredient i WHERE i.code = s.code);
    IF problem IS NOT NULL THEN
        RAISE EXCEPTION 'V19: unknown ingredient codes: %', problem;
    END IF;

    SELECT string_agg(s.code, ', ') INTO problem
    FROM seed_physics s JOIN ingredient i ON i.code = s.code
    WHERE (s.gpp IS NOT NULL AND i.grams_per_piece IS NOT NULL AND i.grams_per_piece <> s.gpp)
       OR (s.density IS NOT NULL AND i.density_g_per_ml IS NOT NULL AND i.density_g_per_ml <> s.density);
    IF problem IS NOT NULL THEN
        RAISE EXCEPTION 'V19: seed would change existing weights of: %', problem;
    END IF;

    SELECT string_agg(code || ':' || unit, ', ') INTO problem
    FROM seed_unit_weight
    WHERE unit NOT IN ('G', 'KG', 'MG', 'OZ', 'LB', 'ML', 'L', 'TSP', 'TBSP', 'CUP', 'GLASS', 'FL_OZ',
                       'PIECE', 'CLOVE', 'SLICE', 'HEAD', 'BUNCH', 'SPRIG', 'PINCH', 'CAN', 'PACKAGE', 'STALK');
    IF problem IS NOT NULL THEN
        RAISE EXCEPTION 'V19: unknown units: %', problem;
    END IF;
END $$;

UPDATE ingredient i
SET grams_per_piece  = coalesce(i.grams_per_piece, s.gpp),
    density_g_per_ml = coalesce(i.density_g_per_ml, s.density),
    updated_at       = now()
FROM seed_physics s
WHERE s.code = i.code
  AND ((i.grams_per_piece IS NULL AND s.gpp IS NOT NULL) OR (i.density_g_per_ml IS NULL AND s.density IS NOT NULL));

INSERT INTO ingredient_unit_weight (ingredient_id, unit, grams)
SELECT i.id, s.unit, s.grams
FROM seed_unit_weight s
JOIN ingredient i ON i.code = s.code;

-- ---------------------------------------------------------------------------
-- Nutrients taken from a wrong FDC food (NEEDS_REVIEW analysis, 18.12.2026). The fixed FDC food is set by id and
-- the wrong values are cleared: the NUTRIENTS stage of the import fetches them again before recipes are
-- recalculated. Until then recipes with these ingredients stay IMPORTED.
--   sausage      167811 Pork, fresh, backfat (812 kcal)      -> 172968 Frankfurter, meat (290 kcal)
--   lamb         168148 (73 kcal, 0.3 g fat)                 -> 174311 Lamb, leg, whole, lean and fat, raw (230 kcal)
--   coconut_milk 170171 (357 kcal, sweetened)                -> 170173 Nuts, coconut milk, canned (197 kcal)
--   bacon        2514745 (228 kcal)                          -> 168277 Pork, cured, bacon, unprepared (393 kcal)
--   pork         2646168 Pork loin (168 kcal): eda.ru recipes mostly use neck, shoulder and ribs
--                                                            -> 167843 Pork, fresh, shoulder, whole, raw (236 kcal)
-- ---------------------------------------------------------------------------
CREATE TEMPORARY TABLE seed_fdc (
    code   VARCHAR(64) PRIMARY KEY,
    fdc_id VARCHAR(32)
) ON COMMIT DROP;

INSERT INTO seed_fdc (code, fdc_id) VALUES
('sausage',      '172968'),
('lamb',         '174311'),
('coconut_milk', '170173'),
('bacon',        '168277'),
('pork',         '167843');

DO $$
DECLARE
    problem TEXT;
BEGIN
    SELECT string_agg(s.code, ', ') INTO problem
    FROM seed_fdc s LEFT JOIN ingredient i ON i.code = s.code
    WHERE i.id IS NULL OR i.nutrient_source = 'MANUAL';
    IF problem IS NOT NULL THEN
        RAISE EXCEPTION 'V19: unknown or manually maintained ingredients: %', problem;
    END IF;
END $$;

UPDATE ingredient i
SET fdc_id          = s.fdc_id,
    kcal_100        = NULL,
    protein_100     = NULL,
    fat_100         = NULL,
    carbs_100       = NULL,
    fiber_100       = NULL,
    sugar_100       = NULL,
    salt_100        = NULL,
    nutrient_source = NULL,
    updated_at      = now()
FROM seed_fdc s
WHERE s.code = i.code;

-- cottage_cheese: US low-fat cottage cheese (84 kcal) is a different product than Russian tvorog of eda.ru recipes
-- ("Творог", "Творог 9%-ный", "Творожная масса"). Typical 5% tvorog is maintained manually.
UPDATE ingredient
SET kcal_100        = 121,
    protein_100     = 17.2,
    fat_100         = 5.0,
    carbs_100       = 1.8,
    fiber_100       = 0,
    sugar_100       = 1.8,
    salt_100        = 0.1,
    fdc_id          = NULL,
    nutrient_source = 'MANUAL',
    updated_at      = now()
WHERE code = 'cottage_cheese';

-- tuna (V18): the RU name "Тунец (филе)" normalizes to "тунец" (text in brackets is ignored by matching), the alias
-- of tuna_canned. Which of them won depended on the order of ingredient ids.
UPDATE ingredient_i18n
SET name = 'Филе тунца'
WHERE locale = 'ru'
  AND ingredient_id = (SELECT id FROM ingredient WHERE code = 'tuna');
