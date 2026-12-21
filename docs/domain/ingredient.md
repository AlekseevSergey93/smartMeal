# Ingredient (контекст Recipe Catalog / Nutrition)

Абстрактный продукт из рецепта. **Не товар магазина**: товар — это `StoreProduct` в [pricing.md](pricing.md).

## Атрибуты `ingredient`

| Поле | Тип | Описание |
|---|---|---|
| id | UUID | |
| code | string | EN-код, уникальный (`chicken_breast`) |
| category | enum (FK `ingredient_category`) | `MEAT`, `FISH`, `DAIRY`, `VEGETABLE`, `FRUIT`, `GRAIN`, `SPICE`, `OIL`, `OTHER`; переводы — `ingredient_category_i18n`. Пользователь может исключить категорию целиком. Яйца относятся к `OTHER`, их исключают аллергеном `EGGS` |
| base_unit | enum | `G`, `ML`, `PCS` |
| grams_per_piece | numeric, nullable | вес одной штуки (куриное яйцо — 50 г, перепелиное — 9 г) |
| density_g_per_ml | numeric, nullable | для перевода объёма в массу |
| kcal_100, protein_100, fat_100, carbs_100, fiber_100, sugar_100, salt_100 | numeric, nullable | нутриенты на 100 г из импорта FDC или проверенной записи миграции |
| fdc_id | string, nullable | ID записи USDA FoodData Central (если задан — нутриенты берутся по нему) |
| fdc_query | string, nullable | поисковый запрос в FDC (по умолчанию EN-название) |
| nutrient_source | enum, nullable | `FDC` или `MANUAL`; `MANUAL` импорт не перезаписывает |
| is_staple | boolean | обычно есть дома (соль, специи, масло) |
| diet | enum | `VEGAN`, `VEGETARIAN` (молочное, яйца, мёд), `NON_VEGETARIAN` (мясо, рыба, бульон, желатин) — для тегов |
| allergens | set (`ingredient_allergen`) | `GLUTEN`, `LACTOSE`, `NUTS`, `PEANUTS`, `EGGS`, `FISH`, `SHELLFISH`, `SOY`, `SESAME`, `CELERY`, `MUSTARD` |

Переводы: `ingredient_i18n(ingredient_id, locale, name)`.
Вес единицы конкретного ингредиента: `ingredient_unit_weight(ingredient_id, unit, grams)` (миграция `V19`). Он задаёт вес головки чеснока, банки фасоли, стебля сельдерея и лаврового листа и важнее общего правила `MeasureUnit` ([recipe.md](recipe.md)).
Синонимы для сопоставления: `ingredient_alias(ingredient_id, locale, alias)`.

## Поиск
`GET /api/v1/ingredients?q=` (публичный) ищет подстроку без учёта регистра в коде, названиях на всех языках и алиасах. Названия в ответе — на языке из `Accept-Language`. Запрос устроен как `id IN (… UNION …)`: каждая ветка использует свой trigram-индекс (`gin_trgm_ops`, миграция `V5`). Тест `IngredientSearchTest.searchQueryUsesTrigramIndexes` проверяет это через `EXPLAIN`.

## Правила
- `code` неизменяем: на него ссылаются рецепты и товары.
- `grams_per_piece` — вес штуки в том виде, в каком её продают (кочан капусты, утиная грудка): по нему `IngredientPriceCalculator` переводит товары в `PCS`. Если «штука» в рецептах означает другое (лавровый лист, палочка корицы, лаваш), её вес хранится в `ingredient_unit_weight`.
- Нутриенты берутся из USDA FDC (Foundation и SR Legacy; энергия — `Energy`, при отсутствии — Atwater; соль = натрий × 2.5). Ручная правка разрешена с пометкой `nutrient_source = MANUAL`.
- Начальный словарь (~120 ингредиентов с RU/EN-названиями и алиасами) задан миграцией `V3`; расширяется по отчёту несопоставленных строк импорта.
- Ингредиент без сопоставленных товаров в Лимасоле снижает `availability_score` рецептов, в которых используется.

## Расширение словаря

По отчётам `MATCHING_REPORT` и [проверки КБЖУ](../recipe-review.md) сверяем название, форму продукта, единицы и нутриенты. Если для разных продуктов использовался один код, добавляем отдельные записи с переводами, алиасами, аллергенами и диетой. В V24 точечные исключения пользователей распространяются и на выделенные подвиды. Существующие ID сохраняются. Выбор среди одинаково точных совпадений стабилен по коду. Для известных спорных названий указываем полный синоним.

После миграции запускаем `REPARSE,NUTRIENTS,RECALCULATE,DEDUP`. Стадия `REPARSE` повторяет сопоставление по исходным строкам. Для товаров используем [повторное сопоставление](pricing.md#повторное-сопоставление-после-изменения-словаря) с пересчётом доступности и стоимости. Источники и итоги V24 приведены в [описании словаря](../ingredient-dictionary.md#исправления-после-проверки-калорийности-v24).
