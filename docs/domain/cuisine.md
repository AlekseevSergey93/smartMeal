# Cuisine (справочник)

| code | RU |
|---|---|
| `RUSSIAN` | Русская |
| `GREEK` | Греческая / кипрская |
| `ITALIAN` | Итальянская |
| `FRENCH` | Французская |
| `JAPANESE` | Японская |
| `ASIAN` | Азиатская |
| `MEXICAN` | Мексиканская |
| `AMERICAN` | Американская |
| `MEDITERRANEAN` | Средиземноморская |
| `OTHER` | Другая |

Значения источников (`recipeCuisine` в JSON-LD, разделы eda.ru и allrecipes) сводятся к этим кодам таблицей соответствий. Переводы: `cuisine_i18n`.

Хранение: `cuisine(code PK)` + `cuisine_i18n(cuisine_code, locale, name)`; рецепт ссылается на код. Коды неизменяемы, значения заданы миграцией `V3`.
