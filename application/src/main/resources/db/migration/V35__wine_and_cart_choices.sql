-- Respect existing group exclusions when splitting the old OTHER category.
INSERT INTO ingredient_category (code) VALUES ('ALCOHOL');
INSERT INTO ingredient_category_i18n VALUES ('ALCOHOL','ru','Алкоголь'), ('ALCOHOL','en','Alcohol');
INSERT INTO user_excluded_ingredient_category (user_id, category)
SELECT user_id, 'ALCOHOL' FROM user_excluded_ingredient_category WHERE category = 'OTHER';

UPDATE ingredient SET category = 'ALCOHOL', updated_at = now()
WHERE code IN ('wine','fortified_wine','rum','brandy','liqueur','cream_liqueur','amaretto',
               'beer','cider','sake','vodka','tequila','gin','whisky','mirin');

-- Preserve the existing measures and nutrition. Only the two dry variants are eligible for retail offers.
CREATE TEMP TABLE wine_split (code text PRIMARY KEY, parent text, ru text, en text, category text) ON COMMIT DROP;
INSERT INTO wine_split VALUES
 ('wine_white_dry','wine','Белое сухое вино','Dry white wine','ALCOHOL'),
 ('wine_red_dry','wine','Красное сухое вино','Dry red wine','ALCOHOL'),
 ('wine_white','wine','Белое вино','White wine','ALCOHOL'),
 ('wine_red','wine','Красное вино','Red wine','ALCOHOL'),
 ('wine_white_sweet','wine','Белое сладкое вино','Sweet white wine','ALCOHOL'),
 ('wine_red_sweet','wine','Красное сладкое вино','Sweet red wine','ALCOHOL'),
 ('wine_white_semi_sweet','wine','Белое полусладкое вино','Semi-sweet white wine','ALCOHOL'),
 ('wine_red_semi_sweet','wine','Красное полусладкое вино','Semi-sweet red wine','ALCOHOL'),
 ('wine_white_semi_dry','wine','Белое полусухое вино','Semi-dry white wine','ALCOHOL'),
 ('wine_red_semi_dry','wine','Красное полусухое вино','Semi-dry red wine','ALCOHOL'),
 ('wine_sparkling','wine','Игристое вино','Sparkling wine','ALCOHOL'),
 ('wine_sauce','wine','Красный винный соус','Red wine sauce','OTHER'),
 ('herring_wine_sauce','herring','Сельдь в красном винном соусе','Herring in red wine sauce','FISH'),
 ('cider_alcohol_free','cider','Безалкогольный сидр','Non-alcoholic cider','OTHER'),
 ('bitter_alcohol_free','liqueur','Безалкогольный биттер','Non-alcoholic bitters','OTHER');

INSERT INTO ingredient (id,code,category,base_unit,diet,density_g_per_ml,grams_per_piece,
    nutrient_source,fdc_id,fdc_query,kcal_100,protein_100,fat_100,carbs_100,fiber_100,sugar_100,salt_100)
SELECT gen_random_uuid(),v.code,v.category,p.base_unit,p.diet,p.density_g_per_ml,p.grams_per_piece,
    p.nutrient_source,p.fdc_id,p.fdc_query,p.kcal_100,p.protein_100,p.fat_100,p.carbs_100,p.fiber_100,p.sugar_100,p.salt_100
FROM wine_split v JOIN ingredient p ON p.code=v.parent;
-- Keep legacy estimates where present, but never look up a sauce or a 0% drink as an alcoholic beverage.
UPDATE ingredient SET fdc_id=NULL, fdc_query=NULL,
    nutrient_source=CASE WHEN kcal_100 IS NOT NULL THEN 'MANUAL' END
WHERE code IN ('wine_sauce','cider_alcohol_free','bitter_alcohol_free');

INSERT INTO ingredient_i18n (ingredient_id,locale,name)
SELECT i.id,n.locale,n.name FROM wine_split v JOIN ingredient i USING(code)
CROSS JOIN LATERAL (VALUES ('ru',v.ru),('en',v.en)) n(locale,name);
DELETE FROM ingredient_alias a USING ingredient i WHERE a.ingredient_id=i.id AND i.code='wine'
    AND a.alias IN ('красный винный соус','белое вино','красное вино','сухое белое вино','сухое красное вино',
                    'white wine','red wine','dry white wine','dry red wine');
UPDATE ingredient_alias SET ingredient_id = (SELECT id FROM ingredient WHERE code='wine_sparkling')
WHERE ingredient_id = (SELECT id FROM ingredient WHERE code='wine')
  AND alias IN ('просекко','сухое шампанское','полусладкое шампанское','полусухое шампанское','розовое шампанское');
INSERT INTO ingredient_alias (ingredient_id,locale,alias)
SELECT i.id,'ru',a.name FROM (VALUES
 ('wine_white_dry','сухое белое вино'), ('wine_red_dry','сухое красное вино'),
 ('wine_sparkling','белое сухое игристое вино'), ('wine_sparkling','игристое полусладкое вино'),
 ('wine_sparkling','игристое сладкое вино')) a(code,name) JOIN ingredient i USING(code);
INSERT INTO user_excluded_ingredient (user_id,ingredient_id)
SELECT e.user_id,i.id FROM wine_split v JOIN ingredient i USING(code)
JOIN ingredient p ON p.code=v.parent JOIN user_excluded_ingredient e ON e.ingredient_id=p.id;
INSERT INTO ingredient_allergen (ingredient_id,allergen)
SELECT i.id,a.allergen FROM wine_split v JOIN ingredient i USING(code)
JOIN ingredient p ON p.code=v.parent JOIN ingredient_allergen a ON a.ingredient_id=p.id;

-- The old wine alias also swallowed herring in wine sauce. Keep both sets of exclusions.
INSERT INTO user_excluded_ingredient (user_id,ingredient_id)
SELECT e.user_id,i.id FROM user_excluded_ingredient e JOIN ingredient p ON p.id=e.ingredient_id
JOIN ingredient i ON i.code='herring_wine_sauce' WHERE p.code='wine' ON CONFLICT DO NOTHING;

UPDATE recipe_ingredient ri SET ingredient_id=i.id
FROM wine_split v JOIN ingredient i USING(code) JOIN ingredient p ON p.code=v.parent
WHERE (ri.ingredient_id=p.id OR (v.code='herring_wine_sauce'
       AND ri.ingredient_id=(SELECT id FROM ingredient WHERE code='wine')))
    AND (lower(ri.name)=lower(v.ru) OR lower(ri.name)=lower(v.en)
    OR EXISTS (SELECT FROM ingredient_alias a WHERE a.ingredient_id=i.id AND a.alias=lower(ri.name)));

INSERT INTO recipe_recalculation (recipe_id)
SELECT DISTINCT ri.recipe_id FROM recipe_ingredient ri JOIN ingredient i ON ri.ingredient_id=i.id
WHERE i.code IN ('herring_wine_sauce','wine_sauce','cider_alcohol_free','bitter_alcohol_free')
ON CONFLICT DO NOTHING;

ALTER TABLE user_preference ADD COLUMN wine_tier varchar(16) NOT NULL DEFAULT 'STANDARD'
    CHECK (wine_tier IN ('ECONOMY','STANDARD','PREMIUM'));

-- Only a user's explicit choice is persistent. Reprice the cart against live offers on every request.
CREATE TABLE shopping_product_choice (
    item_id uuid PRIMARY KEY REFERENCES shopping_item(id) ON DELETE CASCADE,
    product_id uuid NOT NULL REFERENCES store_product(id) ON DELETE CASCADE
);
CREATE INDEX idx_shopping_choice_product ON shopping_product_choice(product_id);
