# Ingredient (контекст Recipe Catalog / Nutrition)

Абстрактный продукт из рецепта. **Не товар магазина**: товар — это `StoreProduct` в [pricing.md](pricing.md).

## Атрибуты `ingredient`

| Поле | Тип | Описание |
|---|---|---|
| id | UUID | |
| code | string | EN-код, уникальный (`chicken_breast`) |
| category | enum | `MEAT`, `FISH`, `DAIRY`, `VEGETABLE`, `FRUIT`, `GRAIN`, `SPICE`, `OIL`, `OTHER` |
| base_unit | enum | `G`, `ML`, `PCS` |
| grams_per_piece | numeric, nullable | вес одной штуки (яйцо — 50 г) |
| density_g_per_ml | numeric, nullable | для перевода объёма в массу |
| kcal_100, protein_100, fat_100, carbs_100, fiber_100, sugar_100, salt_100 | numeric | нутриенты на 100 г |
| fdc_id | string, nullable | ID записи USDA FoodData Central |
| is_staple | boolean | обычно есть дома (соль, специи, масло) |
| allergens | set | `GLUTEN`, `LACTOSE`, `NUTS`, `EGGS`, `FISH`, `SHELLFISH`, `SOY`… |

Переводы: `ingredient_i18n(ingredient_id, locale, name)`.
Синонимы для сопоставления: `ingredient_alias(ingredient_id, locale, alias)`.

## Правила
- `code` неизменяем: на него ссылаются рецепты и товары.
- Нутриенты берутся из USDA FDC. Ручная правка разрешена с пометкой источника.
- Ингредиент без сопоставленных товаров в Лимасоле снижает `availability_score` рецептов, в которых используется.
