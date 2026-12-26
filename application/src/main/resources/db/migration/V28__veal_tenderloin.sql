-- CREA, Veal / Fillet / Raw cut, composition per 100 g edible portion (docs/ingredient-dictionary.md).
-- Rematch recipe lines with REPARSE. Existing store offers, plans and shopping lists keep their IDs.
INSERT INTO ingredient (id, code, category, base_unit, diet, nutrient_source,
                        kcal_100, protein_100, fat_100, carbs_100)
VALUES (gen_random_uuid(), 'veal_tenderloin', 'MEAT', 'G', 'NON_VEGETARIAN', 'MANUAL',
        97, 19, 2.3, 0);

INSERT INTO ingredient_i18n (ingredient_id, locale, name)
SELECT i.id, n.locale, n.name
FROM ingredient i CROSS JOIN (VALUES ('ru', 'Телячья вырезка'), ('en', 'Veal tenderloin')) n(locale, name)
WHERE i.code = 'veal_tenderloin';

DELETE FROM ingredient_alias a USING ingredient i
WHERE a.ingredient_id = i.id AND i.code = 'beef' AND a.locale = 'ru' AND a.alias = 'телячья вырезка';

INSERT INTO ingredient_alias (ingredient_id, locale, alias)
SELECT id, 'en', 'veal fillet' FROM ingredient WHERE code = 'veal_tenderloin';

-- Retain V19's existing piece and slice estimates for lines with no explicit mass.
INSERT INTO ingredient_unit_weight (ingredient_id, unit, grams)
SELECT child.id, w.unit, w.grams
FROM ingredient_unit_weight w JOIN ingredient parent ON parent.id = w.ingredient_id
JOIN ingredient child ON child.code = 'veal_tenderloin'
WHERE parent.code = 'beef' AND w.unit IN ('PIECE', 'SLICE');

-- An existing beef exclusion used to cover this cut as well.
INSERT INTO user_excluded_ingredient (user_id, ingredient_id)
SELECT e.user_id, child.id
FROM user_excluded_ingredient e JOIN ingredient parent ON parent.id = e.ingredient_id
JOIN ingredient child ON child.code = 'veal_tenderloin'
WHERE parent.code = 'beef';
