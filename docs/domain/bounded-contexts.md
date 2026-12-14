# Bounded Contexts

Каждый контекст соответствует модулю приложения (см. [architecture.md](../architecture.md)).

| Контекст | Описание | Документ |
|---|---|---|
| Identity | пользователь, профиль, цель, ограничения | [user.md](user.md) |
| Recipe Catalog | рецепты, ингредиенты, шаги, справочники, импорт | [recipe.md](recipe.md), [ingredient.md](ingredient.md), [cooking-step.md](cooking-step.md) |
| Nutrition | КБЖУ и суточные нормы | [nutrition.md](nutrition.md) |
| Meal Planning | генерация и редактирование меню | [meal-planning.md](meal-planning.md) |
| Shopping | суммарный список покупок, оптимизация корзины | [shopping.md](shopping.md) |
| Pricing | магазины, товары, цены, синхронизация | [pricing.md](pricing.md) |
| i18n | переводы | [ubiquitous-language.md](ubiquitous-language.md) |
| AI Recommendation | подсказки и служебные LLM-задачи | [ai.md](ai.md) |

Справочники: [category.md](category.md), [cuisine.md](cuisine.md), [tags.md](tags.md), [equipment.md](equipment.md).

## Карта контекстов

```mermaid
flowchart LR
    ID[Identity] -- цель, КБЖУ, исключения --> MP[Meal Planning]
    RC[Recipe Catalog] -- рецепты с КБЖУ --> MP
    NUT[Nutrition] -- нутриенты ингредиентов --> RC
    PR[Pricing] -- средняя цена ингредиента --> MP
    MP -- MealPlanSelected --> SH[Shopping]
    RC -- состав рецептов --> SH
    PR -- эффективные цены, фасовка --> SH
    PR -- товары ↔ ингредиенты --> RC
    AI[AI Recommendation] -. подсказки .-> MP
    AI -. перевод, матчинг .-> PR & RC
```

**Главная граница:** Recipe Catalog оперирует абстрактными `Ingredient`, а Pricing — конкретными `StoreProduct`. Связывает их сопоставление `StoreProduct.ingredient_id`, которое принадлежит контексту Pricing.
