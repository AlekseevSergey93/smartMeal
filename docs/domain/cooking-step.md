# CookingStep (контекст Recipe Catalog)

## Атрибуты `recipe_step`

| Поле | Тип | Описание |
|---|---|---|
| id | UUID | |
| recipe_id | FK | |
| number | int | порядковый номер, с 1 |
| duration_min | int, nullable | длительность шага |
| image_path | string, nullable | локально сохранённое фото шага |
| source_image_url | string, nullable | URL фото шага у источника (есть у большинства рецептов eda.ru) |

Переводы: `recipe_step_i18n(step_id, locale, text)`.

## Правила
- Номера шагов внутри рецепта уникальны и непрерывны.
- Текст шага переводится вместе с рецептом при импорте. При изменении исходного текста переводы шага сбрасываются.
