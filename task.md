# План работ

Обозначения: `- [ ]` — не начато, `- [x]` — готово. Критерий готовности указан после «→».

## Зависимости фаз

```mermaid
flowchart LR
    F0[0. Каркас] --> F1[1. Catalog + i18n]
    F0 --> F2[2. Identity / профиль]
    F1 --> F3[3. Planning]
    F2 --> F3
    F3 --> F4[4. Shopping]
    F1 --> F5[5. Pricing]
    F4 --> F6[6. Optimization]
    F5 --> F6
    F3 --> F7[7. AI]
    F3 --> F8[8. Web-клиент]
    F5 -. оценка стоимости .-> F3
```

Фазу 5 можно начать параллельно с фазами 2–4 сразу после фазы 1. До её готовности планировщик работает без учёта бюджета.

---

## Фаза 0 — каркас приложения
- [x] Добавить `SmartMealApplication` с `@SpringBootApplication` → приложение стартует.
- [x] Перенести `application/src/resources` → `application/src/main/resources` → `application.yml` и миграции в classpath.
- [x] Удалить зависимость `jakarta.persistence-api:4.0.0-M6` (конфликт с Boot 3.5 / JPA 3.1).
- [x] Корневой `build.gradle.kts` только объявляет версии плагинов (`apply false`).
- [x] Удалить `.gradle/` из индекса git, добавить в `.gitignore`.
- [x] `User`: добавить `@Entity`, `@Table(name = "users")`.
- [x] Обработка ошибок: `@RestControllerAdvice` (409 при дубле email, в том числе при гонке на unique-индексе; 400 при валидации).
- [x] Подключить Spring Modulith; переложить `user` → `identity` по целевой структуре пакетов.
- [x] Тесты: контекст на Testcontainers, `ApplicationModules.verify()`, тест регистрации → `./gradlew build` зелёный.
- [x] Временная security-конфигурация: `POST /api/v1/users` открыт, остальное требует аутентификации (полноценная — в фазе 2).
- [x] Testcontainers 1.21.4 (1.21.3 из Boot 3.5.4 не работает с Docker Engine 29).
- [x] Порты БД, Redis и приложения настраиваются через `SMARTMEAL_DB_PORT`, `SMARTMEAL_REDIS_PORT`, `SMARTMEAL_PORT` (по умолчанию 5432 / 6379 / 8080) → приложение работает локально рядом с другими проектами.

## Фаза 1 — catalog + i18n + импорт рецептов
- [x] Миграции: `ingredient`, `ingredient_i18n`, `ingredient_alias`, `recipe`, `recipe_i18n`, `recipe_ingredient`, `recipe_step`, `recipe_step_i18n`, справочники (meal_category, cuisine, tag, equipment + `*_i18n`), `raw_recipe`, `recipe_duplicate_candidate`, `translation_cache`; расширение `pg_trgm`.
- [x] Наполнить справочники (category, cuisine, tags, equipment) с переводами; словарь ~120 канонических ингредиентов RU/EN с алиасами.
- [x] Проверить наличие JSON-LD schema.org/Recipe на eda.ru и allrecipes.com → подтверждено для eda.ru (теперь `eda.rambler.ru`, Recipe внутри `@graph`); Allrecipes требует письменного разрешения для скрапинга; владелец проекта подтвердил наличие разрешения, адаптер включён (ADR-4).
- [x] `RecipeSourceParser` + `EdaRuParser`, `AllrecipesParser`: обход sitemap, скачивание с rate limit в `raw_recipe` → сырые данные сохранены, повторный запуск не перекачивает.
- [x] Парсер JSON-LD → доменная модель рецепта.
- [x] Разбор строк ингредиентов RU/EN и таблица конверсий единиц → покрыто unit-тестами.
- [x] Сопоставление ингредиентов с каноническими (словарь; LLM — в фазе 7) → доля несопоставленных в отчёте импорта (на 30 реальных рецептах eda.ru — 14%).
- [x] Импорт нутриентов USDA FoodData Central для ингредиентов; расчёт КБЖУ порции; сверка с `source_kcal` → `NEEDS_REVIEW` при расхождении больше 25%.
- [x] Дедупликация (блокировка, trigram + Jaccard, пороги в конфиге, `duplicate_of`) → тест на известных дублях.
- [x] Перевод RU↔EN (батч, кэш по хэшу) — порт `MachineTranslator`, временная реализация ничего не переводит до фазы 7.
- [x] Скачивание обложек рецептов и опциональных фото шагов в локальное хранилище (`/media/**`).
- [x] Вычисляемые теги и аллергены.
- [x] REST: список рецептов с фильтрами, карточка рецепта, ингредиенты на порцию; `Accept-Language` → ответы на RU и EN.

## Фаза 2 — identity / профиль
- [x] Миграции: `user_profile`, `daily_target`, `user_allergy`, `user_excluded_ingredient`, `user_preference` (+ `user_preference_cuisine`), `weight_history`, `users.locale`.
- [x] Аутентификация для REST: JWT HS256, `POST /api/v1/auth/login` (ADR-8).
- [x] Расчёт суточной нормы (Mifflin–St Jeor + активность + цель, минимум калорий, белок от скорректированного веса) → unit-тесты `DailyTargetCalculatorTest`.
- [x] REST: профиль, цель, аллергии, исключения, ручное переопределение КБЖУ, язык; также предпочтения и история веса → интеграционные тесты `MeControllerTest`.
- [x] Публичный API для planning: `UserPlanningQuery` (норма, ограничения, предпочтения).
- [x] Публичный поиск ингредиентов `GET /api/v1/ingredients?q=` (для выбора исключений на клиенте), trigram-индексы.
- [x] Групповые исключения: категории ингредиентов (справочник с переводами, `/me/excluded-ingredient-categories`).

## Фаза 3 — planning
- [x] Миграции: `meal_plan` (+ `meal_plan_cuisine`), `meal_plan_variant`, `planned_meal`; `event_publication` для Spring Modulith (V6).
- [x] Конфиг `smartmeal.planning`: распределение калорий по слотам (1–6 приёмов), категории слотов, допуски, K, веса оценки, `repeat-interval-days`, порог `availability_score` (не рассчитанный — проходит до фазы 5).
- [x] `MenuGenerator` / `RandomizedScoringGenerator`: фильтр (`catalog.RecipeCandidateQuery`: исключённые ингредиенты, их категории и аллергены из `UserPlanningQuery`), K кандидатов, оценка, 3 лучших непохожих → тесты: попадание в допуски, нет повторов (в том числе с подтверждёнными планами), исключения соблюдены.
- [x] Подбор `portion_multiplier` (ближайший шаг + жадная подстройка по оценке дня).
- [x] Замена блюда: альтернативы по близости КБЖУ и стоимости.
- [x] Ручной режим: остаток КБЖУ и бюджета (бюджет — когда известны цены).
- [x] REST: генерация, выбор варианта, замена, ручной вариант, подтверждение → событие `MealPlanSelected` (event publication registry, ADR-9).
- [x] Генерация на 7 дней ≤ 2 с (NFR-06) → тест генератора на 6000 рецептах и тест REST-запроса.
- [x] Порт `MealCostEstimator` на ценах pricing (после фазы 5): стоимость блюда, бюджет в оценке (по блюдам с известной ценой, пропорционально их калориям) → `RandomizedScoringGeneratorTest`, `MealPlanControllerTest.appliesBudgetWhenPricesAreKnown`.

## Фаза 4 — shopping
- [x] Миграции: `shopping_list`, `shopping_item` (V7).
- [x] Обработчик `MealPlanSelected` (`@ApplicationModuleListener`, асинхронный — `@EnableAsync`, повторная отправка незавершённых событий при старте, идемпотентный) → агрегация ингредиентов с учётом `portion_multiplier`; несопоставленные строки сохраняются (по названию) → тесты `ShoppingListAggregatorTest`, повторная доставка события.
- [x] Вывод в удобных единицах (шт, г/кг, мл/л, округление вверх); блок staple «проверьте дома» → `ConvenientQuantityTest`.
- [x] REST: список покупок, включение и исключение позиций → `ShoppingListControllerTest`.
- [x] ~~Событие `ShoppingListBuilt` для optimization~~ — не нужно: варианты корзины считаются по запросу (фаза 6), потребителя у события нет.

## Фаза 5 — pricing
- [x] Исследование магазинов Лимасола, структуры онлайн-каталогов и условий использования → список магазинов и источников (docs/domain/pricing.md, ADR-10).
- [x] Миграции: `store`, `store_product`, `store_product_i18n`, `price_history`, `scrape_run`, `store_product_snapshot`, ShedLock-таблица (V8).
- [x] `StoreScraper` для METRO (встроенный JSON) и Sklavenitis через Wolt (витрина и API каталога), парсинг фасовки и скидок → `PackParserTest`, `MetroOffersScraperTest`, `WoltStoreSyncTest`.
- [x] `StoreSyncJob`: cron из конфига (общий и по магазину), ShedLock → `StoreSyncJobTest`, `PricingPropertiesTest`.
- [x] Sync: snapshot → sanity check → новые и вернувшиеся → пропавшие (`is_deleted`) → цены + `price_history`, одна транзакция → интеграционные тесты на Testcontainers для всех веток, в том числе abort (`StoreSyncServiceTest`).
- [x] Общий `ProductImportFilter` до дедупликации и снимка, ранняя фильтрация METRO и пропуск исключённых веток Wolt (непродуктовые товары, алкоголь и детское питание). Безалкогольные напитки сохраняются, неизвестные отделы попадают в журнал → `ProductImportFilterTest`, `MetroOffersScraperTest`, `WoltStoreSyncTest`, `StoreSyncServiceTest`. [Проверка и очистка старых каталогов](docs/domain/pricing.md#переход-на-продуктовый-каталог) сохраняет порог защиты 20%.
- [x] Эффективная цена с учётом срока акции → `EffectivePriceTest`.
- [x] Перевод названий EL→EN с кэшем (`AppLocale.EL` — только язык данных; до фазы 7 переводчик-заглушка).
- [x] Сопоставление товар ↔ ингредиент (правила + LLM + confidence) и админ-страница модерации `PENDING` → REST `/api/v1/admin/pricing/matches` (UI — фаза 8, `web/` `/admin/matches`), LLM-классификатор — порт с заглушкой до фазы 7; `ProductMatcherTest`, `ProductEnrichmentServiceTest`, `ProductMatchControllerTest`.
- [x] Пересчёт `availability_score` рецептов и кэша стоимости блюд (Redis) по `PricesUpdated` → `PriceRecalculationServiceTest`; планировщик учитывает бюджет (`PricingMealCostEstimator`).
- [x] Роль администратора (`smartmeal.security.admin-emails` → claim `roles`), `/api/v1/admin/**` только для `ADMIN`; ручная синхронизация `POST /api/v1/admin/pricing/stores/{code}/sync` под той же ShedLock-блокировкой → `StoreSyncControllerTest`, `StoreSyncRunnerTest`.
- [x] Redis недоступен или кэш пуст → стоимость блюд из БД с записью в лог → `RecipeCostQueryTest`, `PriceRecalculationServiceTest`.
- [x] Сравнение цен и наличия по магазинам → METRO и два филиала Sklavenitis на Wolt (Katholiki и Ypsonas), отдельные цены и минимальная сумма заказа для каждого филиала.
- [ ] Перевод названий товаров на RU (`store_product_i18n`) — вместе с LLM-переводчиком фазы 7.

## Фаза 6 — optimization
- [x] Параметры магазинов (`delivery_fee`, `free_delivery_from`, `min_order` — колонки `store`, задаются миграциями; METRO — офлайн, без доставки) и пользователя (`max_stores`, `visit_penalty_eur` из `UserPlanningQuery`); публичные `pricing.StoreOfferQuery` (магазины для покупки и их товары: эффективная цена, фасовка в граммах, ссылка) и `shopping.ShoppingListService.purchaseItems`.
- [x] Подбор упаковок под потребность (`PackSelector`: минимальное число упаковок одного товара, затем самый дешёвый товар, при равной цене — меньше остаток).
- [x] Перебор подмножеств магазинов, целевая функция, 2–3 лучших варианта (`CartOptimizer`, чистый код) → `CartOptimizerTest`, в том числе «специя за €0,50 не создаёт отдельный заказ», порог бесплатной доставки, `min_order`, `max_stores`.
- [x] REST `GET /api/v1/shopping-lists/{id}/cart-options`: варианты корзины, товары по магазинам, ссылки на товары; считается по запросу, без хранения → `CartOptionControllerTest`, ≤ 1 с (NFR-06) — в нём и в `CartOptimizerTest` (10 магазинов, все подмножества).

## Фаза 7 — AI
- [ ] Порт `AiAdvisor`, адаптер Claude API, флаг `smartmeal.ai.enabled`.
- [ ] Подсказки по меню (без PII, с дисклеймером).
- [ ] Вынести перевод и классификацию из фаз 1 и 5 на этот порт: реализовать `MachineTranslator` (i18n) адаптером к Claude API, добавить LLM-сопоставление строк ингредиентов для несопоставленных словарём.

## Фаза 8 — web-клиент
- [x] Модуль `web/`: Vite + React + TypeScript, i18next (RU/EN), переключатель языка → язык аккаунта применяется при входе и сохраняется через `PUT /me/locale`, данные запрашиваются с `Accept-Language`; ключи RU/EN типизированы (`i18n.test.ts`). Dev-сервер проксирует `/api` и `/media` на Spring Boot (CORS не нужен).
- [x] Регистрация и вход, профиль и цель, суточная норма (ручное переопределение и сброс), аллергии и исключения, предпочтения → `App.test.tsx`, `client.test.ts`.
- [x] Каталог (фильтры в URL, пагинация) и карточка рецепта (шаги с фото, ингредиенты на N порций, единицы локализуются на клиенте).
- [x] Генерация меню: 3 варианта на день, выбор варианта, замена блюда карточками альтернатив, ручной режим (пустые позиции, остаток КБЖУ и бюджета), подтверждение → `PlanPage.test.tsx`.
- [x] Список покупок (включение и исключение позиций, блок «проверьте дома»), варианты корзины со ссылками и экономией → `ShoppingListPage.test.tsx`.
- [x] Refresh token в HttpOnly cookie (ADR-8): access token 15 мин в памяти, ротация с обнаружением повторного использования (отзыв цепочки), `POST /auth/refresh`, `POST /auth/logout`, миграция V9; SPA восстанавливает сессию после перезагрузки, на 401 — single-flight refresh и повтор запроса → `AuthControllerTest`, `client.test.ts`, `App.test.tsx`.
- [x] Автоматический опрос списка покупок после подтверждения плана (строится асинхронно, ADR-9): каждые 2 с до 30 попыток, затем ручной повтор → `usePolling.test.ts`, `PlanPage.test.tsx`.
- [x] Админ-страница модерации сопоставлений товаров (`/admin/matches`, только `ADMIN`) — UI к REST фазы 5.
- [ ] AI-подсказки (если включены) — после фазы 7: на бэкенде ещё нет модуля `ai` и эндпоинта.

## Документация (сквозная)
- [x] Актуализировать README и `docs/` под согласованную архитектуру.
- [ ] Обновлять `docs/domain/*` при изменении модели в каждой фазе.
