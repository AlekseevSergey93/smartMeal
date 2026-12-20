INSERT INTO meal_category (code) VALUES ('DRINK'), ('SAUCE'), ('MARINADE'), ('PRESERVE');

INSERT INTO meal_category_i18n (meal_category_code, locale, name) VALUES
    ('DRINK', 'en', 'Non-alcoholic drink'), ('DRINK', 'ru', 'Безалкогольный напиток'),
    ('SAUCE', 'en', 'Sauce or condiment'), ('SAUCE', 'ru', 'Соус или приправа'),
    ('MARINADE', 'en', 'Marinade'), ('MARINADE', 'ru', 'Маринад'),
    ('PRESERVE', 'en', 'Preserve or preparation'), ('PRESERVE', 'ru', 'Заготовка');
