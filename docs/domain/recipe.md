# Recipe (контекст Recipe Catalog)

## Атрибуты `recipe`

| Поле | Тип | Описание |
|---|---|---|
| id | UUID | |
| code | string | EN-код, уникальный (`chicken_teriyaki`) |
| cuisine_id | FK | см. [cuisine.md](cuisine.md) |
| meal_category | enum | см. [category.md](category.md) |
| servings | int | порций в исходном рецепте |
| cook_time_min | int | общее время |
| difficulty | enum | `EASY`, `MEDIUM`, `HARD` |
| image_path | string | локально сохранённое фото |
| source | enum | `EDA_RU`, `ALLRECIPES` |
| source_url | string | |
| source_kcal | numeric | калории порции по данным источника (для сверки) |
| kcal_portion, protein_portion, fat_portion, carbs_portion, fiber_portion | numeric | рассчитанные КБЖУ порции (денормализованы) |
| availability_score | numeric 0..1 | доля ингредиентов, доступных в Лимасоле |
| duplicate_of | FK recipe, nullable | ссылка на канонический рецепт |
| status | enum | `IMPORTED`, `NEEDS_REVIEW`, `ACTIVE`, `HIDDEN` |
| created_at, updated_at | timestamptz | |

Переводы: `recipe_i18n(recipe_id, locale, title, description)`.

Связи:
- `recipe_ingredient(recipe_id, ingredient_id, quantity, unit, grams_per_portion, original_text)`
- `recipe_step` — см. [cooking-step.md](cooking-step.md)
- `recipe_tag(recipe_id, tag_id)` — см. [tags.md](tags.md)
- `recipe_equipment(recipe_id, equipment_id)` — см. [equipment.md](equipment.md)
- allergens вычисляются из ингредиентов

## Правила
- В подборе меню участвуют только рецепты со статусом `ACTIVE`, `duplicate_of IS NULL` и `availability_score ≥ порог` (конфиг).
- КБЖУ пересчитываются при изменении состава.
- Если |рассчитанные ккал − `source_kcal`| / `source_kcal` > 25%, рецепт получает статус `NEEDS_REVIEW`.

## Импорт (разовый)

```mermaid
flowchart LR
    A[sitemap / каталог] --> B[скачивание с rate limit]
    B --> C[(raw_recipe: source, url, payload)]
    C --> D[парсинг JSON-LD schema.org/Recipe]
    D --> E[разбор строк ингредиентов,<br/>нормализация в г/мл]
    E --> F[сопоставление с Ingredient<br/>словарь + LLM]
    F --> G[расчёт КБЖУ]
    G --> H[дедупликация]
    H --> I[перевод RU↔EN]
    I --> J[скачивание фото]
```

- Адаптеры: `RecipeSourceAdapter` → `EdaRuAdapter`, `AllrecipesAdapter`.
- `raw_recipe(id, source, url, payload, fetched_at)` позволяет перезапускать парсинг без повторного обхода.
- Таблица конверсий единиц: ст. л., ч. л., стакан, cup, tbsp, tsp, oz, lb, шт. → граммы/мл (с плотностью ингредиента при необходимости). Значения «по вкусу» и «щепотка» помечаются как staple с нулевым весом.

## Дедупликация
1. Выполняется после сопоставления ингредиентов с каноническими кодами (не зависит от языка).
2. Блокировка кандидатов: одинаковая `meal_category` и общий основной ингредиент (белок).
3. Дубль: trigram similarity EN-названий > `title-threshold` (0.7) **и** Jaccard по кодам ингредиентов > `ingredients-threshold` (0.8). Пороги задаются в конфиге.
4. Пограничные пары (0.6–0.8) уходят в ручную проверку.
5. Канонический рецепт — с более полными данными (фото шагов, КБЖУ источника). У остальных проставляется `duplicate_of`.
