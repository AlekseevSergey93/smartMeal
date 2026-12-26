-- grams_per_portion remains the purchasing quantity. NULL means no separate yield is known.
ALTER TABLE recipe_ingredient ADD COLUMN edible_grams_per_portion numeric(12,2),
    ADD CONSTRAINT recipe_ingredient_yield_check CHECK (edible_grams_per_portion IS NULL OR
        (grams_per_portion IS NOT NULL AND edible_grams_per_portion > 0
         AND edible_grams_per_portion <= grams_per_portion));

-- USDA SR Legacy 175163, Fish, yellowtail, mixed species, raw. No canned or smoked variants.
INSERT INTO ingredient (id, code, category, base_unit, diet, nutrient_source, fdc_id,
                        kcal_100, protein_100, fat_100, carbs_100, fiber_100)
VALUES (gen_random_uuid(), 'hamachi', 'FISH', 'G', 'NON_VEGETARIAN', 'FDC', '175163',
        146, 23.14, 5.24, 0, 0);
INSERT INTO ingredient_i18n (ingredient_id, locale, name)
SELECT id, locale, name FROM ingredient CROSS JOIN (VALUES
    ('ru', 'Хамачи'), ('en', 'Hamachi')) t(locale, name) WHERE code = 'hamachi';
INSERT INTO ingredient_allergen (ingredient_id, allergen)
SELECT id, 'FISH' FROM ingredient WHERE code = 'hamachi';
