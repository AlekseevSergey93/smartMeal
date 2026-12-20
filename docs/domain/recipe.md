# Recipe (контекст Recipe Catalog)

## Атрибуты `recipe`

| Поле | Тип | Описание |
|---|---|---|
| id | UUID | |
| code | string | EN-код, уникальный (`chicken_teriyaki`) |
| cuisine_code | FK, nullable | см. [cuisine.md](cuisine.md) |
| meal_category | FK, nullable | см. [category.md](category.md); `NULL` — не определена или напиток исключён из-за возможного алкоголя, рецепт не активируется |
| servings | int | порций в исходном рецепте |
| cook_time_min | int | общее время |
| difficulty | enum | `EASY`, `MEDIUM`, `HARD`; источники её не дают — оценивается по времени, числу шагов и ингредиентов |
| image_path | string | локально сохранённое фото (путь относительно хранилища, отдаётся по `/media/**`) |
| source_image_url | string | URL фото у источника |
| source | enum | `EDA_RU` |
| source_url | string | уникальный, ключ повторного импорта |
| source_locale | string | язык источника (`ru` для eda.ru) |
| source_keywords | text | ключевые слова источника (для тега `HEALTHY`) |
| source_kcal | numeric | калории порции по данным источника (для сверки) |
| kcal_portion, protein_portion, fat_portion, carbs_portion, fiber_portion | numeric | рассчитанные КБЖУ порции (денормализованы) |
| availability_score | numeric 0..1 | доля ингредиентов, доступных в Лимасоле |
| duplicate_of | FK recipe, nullable | ссылка на канонический рецепт |
| status | enum | `IMPORTED`, `NEEDS_REVIEW`, `ACTIVE`, `HIDDEN` (см. правила) |
| created_at, updated_at | timestamptz | |

Переводы: `recipe_i18n(recipe_id, locale, title, description)`.

Связи:
- `recipe_ingredient(recipe_id, position, ingredient_id, name, quantity, unit, grams_per_portion, to_taste, original_text)` — одна строка источника; `ingredient_id` пуст, пока строка не сопоставлена; `quantity`/`unit` — на весь рецепт, `grams_per_portion` — на порцию (пуст, если вес не выводится: «1 банка», «1 головка»)
- `recipe_step` — см. [cooking-step.md](cooking-step.md)
- `recipe_tag(recipe_id, tag_id)` — см. [tags.md](tags.md)
- `recipe_equipment(recipe_id, equipment_id)` — см. [equipment.md](equipment.md)
- `recipe_allergen(recipe_id, allergen)` — вычисляется из ингредиентов
- `recipe_duplicate_candidate(recipe_id, candidate_id, title_similarity, ingredient_similarity)` — пограничные пары для ручной проверки

## Правила
- В подборе меню участвуют только рецепты со статусом `ACTIVE`, `duplicate_of IS NULL`, с категорией из `MealCategory.STANDALONE` и КБЖУ и `availability_score ≥ порог` (`smartmeal.planning.min-availability`). Пока оценка доступности не рассчитана (`NULL`, до фазы 5 pricing), рецепт фильтр проходит. Отбор — публичный `RecipeCandidateQuery` (вместе с ограничениями пользователя), см. [meal-planning.md](meal-planning.md).
- КБЖУ пересчитываются при изменении состава. КБЖУ считается, только если у всех строк с весом есть сопоставленный ингредиент с нутриентами; частичная сумма занизила бы калории, поэтому иначе КБЖУ пусты.
- Статус вычисляется автоматически (кроме `HIDDEN`, который ставится вручную и не меняется):
  - `IMPORTED` — данные неполные: есть несопоставленные строки, КБЖУ не посчитаны или не определена категория;
  - `NEEDS_REVIEW` — данные полные, но |рассчитанные ккал − `source_kcal`| / `source_kcal` > 25% (`smartmeal.catalog.rules.max-kcal-deviation`);
  - `ACTIVE` — данные полные и согласованы с источником.
- Теги `VEGAN`, `VEGETARIAN`, `GLUTEN_FREE` ставятся только при полностью сопоставленном составе: несопоставленная строка может оказаться чем угодно.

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

- `EdaRuParser` реализует `RecipeSourceParser` и использует общий разбор JSON-LD (ADR-4).
- В режиме `PILOT` для каждой пары `source` и `pilot_id` учитываются только успешно разобранные рецепты. Оставшиеся `FETCHED` этой партии разбираются до обращения к сайту. В `catalog_source_pause` хранится срок возобновления запросов после 429.
- Этап `IMAGES` по умолчанию загружает только обложки, включая недостающие фото ранее импортированных блюд. Фото шагов опциональны, их исходные ссылки остаются в БД.
- `raw_recipe(id, source, url, pilot_id, payload jsonb, http_status, status, error, recipe_id, fetched_at, parsed_at)` хранит JSON-LD рецепта и позволяет перезапускать парсинг без повторного обхода. Статусы: `FETCHED`, `NO_RECIPE` (страница без JSON-LD или 404 — больше не запрашивается), `FETCH_FAILED` (повторяется при следующем обходе), `PARSED`, `PARSE_FAILED`.
- Форматы строк ингредиентов: «название, количество» (eda.ru: «Сербская брынза, 40 г», «Соль, 1 по вкусу») и «количество единица название» (англоязычные и универсальные форматы: «1 (14.5 ounce) can diced tomatoes»).
- Сопоставление (временно, до LLM в фазе 7): словарь названий и алиасов `ingredient_alias`; слова сравниваются с учётом словоформ, побеждает самый специфичный термин («красный лук» сильнее «лук»). Отчёт импорта показывает долю несопоставленных строк и самые частые из них — кандидаты в алиасы.
- Таблица конверсий единиц (`MeasureUnit`): масса (г, кг, oz, lb) → граммы; объём (мл, л, ч. л. = 5 мл, ст. л. = 15 мл, стакан = 200 мл, cup = 240 мл) → граммы через плотность ингредиента (жидкости без плотности — 1 г/мл); штуки, зубчики, ломтики, головки → `grams_per_piece`; пучок = 30 г, веточка = 2 г; «по вкусу», «щепотка» и «дэш» — 0 г; у банки, упаковки и стебля общего веса нет. Собственный вес единицы ингредиента (`ingredient_unit_weight`: головка чеснока 45 г, банка фасоли 240 г, стебель сельдерея 40 г) важнее общего правила. Если вес не выведен, строка остаётся без `grams_per_portion`, а рецепт — `IMPORTED`.

## Дедупликация
1. Выполняется после сопоставления ингредиентов с каноническими кодами (не зависит от языка).
2. Блокировка кандидатов: одинаковая `meal_category` и общий основной ингредиент (мясо/рыба с наибольшим весом, иначе самый весомый ингредиент).
3. Дубль: trigram similarity названий > `title-threshold` (0.7) **и** Jaccard по кодам ингредиентов > `ingredients-threshold` (0.8). Названия сравниваются на EN, а если у пары нет общего EN — на общем языке; без общего языка пара не сравнивается (до перевода межъязыковые дубли не находятся). Trigram-сходство реализовано в Java с семантикой `pg_trgm.similarity()`.
4. Пограничные пары (обе метрики ≥ `review-threshold` = 0.6, но не дубль) уходят в `recipe_duplicate_candidate`.
5. Канонический рецепт — с более полными данными (фото шагов, КБЖУ источника). У остальных проставляется `duplicate_of`.
