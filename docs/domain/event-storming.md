# Event Storming

## Основной поток

| Тип | Название | Модуль | Описание |
|---|---|---|---|
| Command | `RegisterUser` | identity | регистрация |
| Event | `UserRegistered` | identity | |
| Command | `UpdateProfile` | identity | цель, параметры, исключения |
| Event | `DailyTargetCalculated` | nutrition | суточная норма КБЖУ |
| Command | `GenerateMealPlan` | planning | дни, приёмы пищи, КБЖУ, бюджет, кухни |
| Event | `MealPlanGenerated` | planning | до 3 вариантов на день |
| Command | `ReplaceMeal` | planning | замена блюда в слоте |
| Command | `SelectDayVariant` | planning | выбор варианта дня |
| Command | `ConfirmMealPlan` | planning | |
| Event | `MealPlanSelected` | planning | блюда выбранных вариантов; хранится в event publication registry |
| Policy | «Когда план выбран — построить список покупок» | shopping | |
| Event | `ShoppingListBuilt` | shopping | будет добавлено в фазе 6 вместе с потребителем (optimization) |
| Policy | «Когда список построен — рассчитать корзины» | optimization | |
| Event | `CartOptionsCalculated` | optimization | |
| Read model | Варианты корзины + ссылки | optimization | |

## Синхронизация цен

| Тип | Название | Модуль | Описание |
|---|---|---|---|
| Trigger | cron из конфига | pricing | |
| Command | `SyncStore(store)` | pricing | |
| Event | `ScrapeCompleted` | pricing | снимок записан |
| Event | `ScrapeFailed` | pricing | ошибка или не пройден sanity check |
| Event | `ProductsAdded` / `ProductsRemoved` / `PricesUpdated` | pricing | результаты diff |
| Policy | «Новые товары — на перевод и сопоставление» | pricing, i18n, ai | |
| Policy | «Цены обновлены — пересчитать стоимость блюд» | planning | кэш оценок |

## Импорт рецептов (разовый)

| Тип | Название | Модуль |
|---|---|---|
| Command | `ImportRecipes(source)` | catalog |
| Event | `RawRecipesFetched` | catalog |
| Event | `RecipesParsed` | catalog |
| Event | `IngredientsMatched` | catalog |
| Event | `RecipesDeduplicated` | catalog |
| Event | `RecipesTranslated` | i18n |
