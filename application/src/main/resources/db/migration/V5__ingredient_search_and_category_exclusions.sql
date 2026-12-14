-- Ingredient search: trigram indexes for ILIKE '%...%' over code, names and aliases.
CREATE INDEX idx_ingredient_code_trgm ON ingredient USING gin (code gin_trgm_ops);
CREATE INDEX idx_ingredient_i18n_name_trgm ON ingredient_i18n USING gin (name gin_trgm_ops);
CREATE INDEX idx_ingredient_alias_trgm ON ingredient_alias USING gin (alias gin_trgm_ops);

-- Ingredient category becomes reference data with translations (used for group exclusions).
CREATE TABLE ingredient_category (
    code VARCHAR(16) PRIMARY KEY
);

CREATE TABLE ingredient_category_i18n (
    ingredient_category_code VARCHAR(16)  NOT NULL REFERENCES ingredient_category (code),
    locale                   VARCHAR(5)   NOT NULL,
    name                     VARCHAR(100) NOT NULL,
    PRIMARY KEY (ingredient_category_code, locale)
);

INSERT INTO ingredient_category (code) VALUES
    ('MEAT'), ('FISH'), ('DAIRY'), ('VEGETABLE'), ('FRUIT'), ('GRAIN'), ('SPICE'), ('OIL'), ('OTHER');

INSERT INTO ingredient_category_i18n (ingredient_category_code, locale, name) VALUES
    ('MEAT',      'en', 'Meat and poultry'),   ('MEAT',      'ru', 'Мясо и птица'),
    ('FISH',      'en', 'Fish and seafood'),   ('FISH',      'ru', 'Рыба и морепродукты'),
    ('DAIRY',     'en', 'Dairy'),              ('DAIRY',     'ru', 'Молочные продукты'),
    ('VEGETABLE', 'en', 'Vegetables'),         ('VEGETABLE', 'ru', 'Овощи'),
    ('FRUIT',     'en', 'Fruit and berries'),  ('FRUIT',     'ru', 'Фрукты и ягоды'),
    ('GRAIN',     'en', 'Grains and pasta'),   ('GRAIN',     'ru', 'Крупы и макароны'),
    ('SPICE',     'en', 'Spices and herbs'),   ('SPICE',     'ru', 'Специи и травы'),
    ('OIL',       'en', 'Oils and fats'),      ('OIL',       'ru', 'Масла и жиры'),
    ('OTHER',     'en', 'Other'),              ('OTHER',     'ru', 'Другое');

ALTER TABLE ingredient
    ADD CONSTRAINT fk_ingredient_category FOREIGN KEY (category) REFERENCES ingredient_category (code);

-- Group exclusions of a user: no ingredient of these categories in the menu.
CREATE TABLE user_excluded_ingredient_category (
    user_id  UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category VARCHAR(16) NOT NULL REFERENCES ingredient_category (code),
    PRIMARY KEY (user_id, category)
);
