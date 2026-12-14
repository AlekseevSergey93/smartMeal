# Архитектура

## Стиль: модульный монолит

Одно Spring Boot-приложение, разбитое на модули с явными границами (**Spring Modulith**). Модули общаются через публичные API-сервисы и доменные события. Микросервисы не нужны: один пользователь, одна БД, небольшая нагрузка. При необходимости модуль (например, `pricing` со скраперами) выносится в отдельный сервис без изменения остальных.

## Модули

| Модуль | Ответственность | Ключевые сущности |
|---|---|---|
| `identity` | регистрация, профиль, цель, аллергии, исключения, язык | User, Profile, Goal, Allergy |
| `catalog` | рецепты, ингредиенты, шаги, справочники, импорт, дедупликация | Recipe, Ingredient, RecipeStep, Cuisine, Category, Tag |
| `nutrition` | расчёт КБЖУ, суточные нормы | NutritionFacts, DailyTarget |
| `planning` | генерация вариантов меню, замена блюда | MealPlan, DayVariant, PlannedMeal |
| `shopping` | суммарный список ингредиентов на период | ShoppingList, ShoppingItem |
| `pricing` | магазины, товары, цены, скидки, синхронизация, матчинг | Store, StoreProduct, PriceHistory, ScrapeRun |
| `optimization` | выбор магазинов и корзины | CartOption, StoreCart |
| `i18n` | хранение и выдача переводов, перевод текстов (RU/EN/EL) | Translation |
| `ai` | порт к LLM: подсказки, перевод, классификация | AiAdvisor |

## Схема модулей

```mermaid
flowchart LR
    WEB[web: React + TS + i18next] -->|REST, Accept-Language| API

    subgraph APP[application: Spring Boot + Modulith]
        API[REST controllers]
        ID[identity]
        CAT[catalog]
        NUT[nutrition]
        PL[planning]
        SH[shopping]
        PR[pricing]
        OPT[optimization]
        I18N[i18n]
        AI[ai]
    end

    API --> ID & CAT & PL & SH & OPT & AI
    PL --> CAT & NUT & ID & PR
    CAT --> NUT & I18N
    SH --> CAT
    OPT --> SH & PR
    PR --> I18N
    I18N --> AI
    PR -. матчинг .-> AI
    CAT -. матчинг .-> AI

    APP --> PG[(PostgreSQL)]
    APP --> RD[(Redis)]
    PR --> SITES[[сайты магазинов]]
    CAT --> RSITES[[eda.ru, allrecipes.com]]
    NUT --> FDC[[USDA FoodData Central]]
    AI --> LLM[[Claude API]]
```

## Поток событий

```mermaid
sequenceDiagram
    participant U as Пользователь
    participant PL as planning
    participant SH as shopping
    participant OPT as optimization
    participant PR as pricing
    U->>PL: GenerateMealPlan(параметры)
    PL-->>U: MealPlanGenerated (до 3 вариантов на день)
    U->>PL: ReplaceMeal / SelectVariant
    U->>PL: ConfirmMealPlan
    PL->>SH: MealPlanSelected
    SH->>OPT: ShoppingListBuilt
    OPT->>PR: запрос эффективных цен
    OPT-->>U: CartOptionsCalculated
    Note over PR: по cron: ScrapeCompleted → PricesUpdated → пересчёт оценок стоимости блюд
```

## Технологии

| Область | Выбор |
|---|---|
| Язык / платформа | Java 21, Spring Boot 3.5, Spring Modulith |
| Хранилище | PostgreSQL 17 (+ `pg_trgm` для дедупликации), Flyway |
| События | Spring Modulith events, registry в PostgreSQL (`spring-modulith-starter-jdbc`) |
| Кэш | Redis (оценки стоимости блюд, переводы) |
| Расписание | `@Scheduled(cron = "${...}")` + ShedLock |
| Парсинг | Jsoup (HTML, sitemap), JSON-LD schema.org/Recipe; Playwright — только если понадобится для магазинов (фаза 5) |
| Картинки | локальное хранилище / MinIO |
| LLM | Claude API через порт `AiAdvisor` |
| Frontend | React + TypeScript (Vite), i18next |
| Тесты | JUnit 5, Testcontainers, Spring Modulith `ApplicationModuleTest` |

## Ключевые решения

### ADR-1. Модульный монолит вместо микросервисов
Один разработчик и один пользователь. Границы модулей проверяются тестом Spring Modulith, поэтому деградация в «большой ком» ловится на сборке.

### ADR-2. Переводы в `*_i18n` таблицах
Сущность хранит стабильный английский `code`, переводы лежат в `<entity>_i18n(entity_id, locale, ...)`. Новый язык добавляется строками, без миграций схемы. Переводы выполняются один раз при импорте и кэшируются по хэшу исходного текста. Статичные тексты интерфейса переводятся на фронтенде.

### ADR-3. КБЖУ считаем сами по USDA FoodData Central
Данные источников рецептов неоднородны, поэтому КБЖУ блюда = Σ(граммы ингредиента × нутриенты на 100 г). Значение источника хранится для сверки: при расхождении больше 25% рецепт уходит в ручную проверку.

### ADR-4. Импорт рецептов: JSON-LD + staging + межъязыковая дедупликация
Общий парсер schema.org/Recipe и тонкие адаптеры (`RecipeSourceAdapter`) под каждый сайт. В `raw_recipe` сохраняется JSON-LD-узел рецепта (не весь HTML: страница eda.ru весит ~650 КБ), этого достаточно для повторного разбора без обхода сайта. Дедупликация идёт после сопоставления ингредиентов с каноническими кодами: trigram-сходство названий (EN, а до перевода — общий язык пары) и Jaccard по кодам ингредиентов.

Проверено при реализации (12.2026):
- eda.ru переехал на `eda.rambler.ru`, отдаёт статический HTML с JSON-LD (Recipe внутри `@graph`), фото есть у каждого шага; Playwright не нужен. Sitemap — `map_RecipePagesGroup_*.xml.gz`, ~58 тыс. рецептов. `robots.txt` для `*` запрещает только `/search`.
- allrecipes.com в `robots.txt` и условиях использования прямо запрещает автоматический скрапинг, создание датасетов и использование контента с LLM без письменного разрешения. Адаптер реализован по решению владельца проекта, но в `smartmeal.catalog.import.sources` по умолчанию только `EDA_RU`; включение — осознанный риск владельца.

Импорт запускается стадиями (`smartmeal.catalog.import.stages`), каждая идемпотентна: `CRAWL → PARSE → NUTRIENTS → DEDUP → TRANSLATE → IMAGES` (+ `REPARSE`, `RECALCULATE`). Сопоставление ингредиентов и перевод до фазы 7 работают на временных реализациях: словарь с алиасами и `MachineTranslator`, который ничего не переводит (API отдаёт текст на языке источника, поле `locale` в ответе это показывает).

### ADR-5. Синхронизация цен: snapshot + set-based diff + история
Выгрузка пишется в `store_product_snapshot`, затем в одной транзакции выполняются: sanity check → вставка новых и восстановление вернувшихся → пометка пропавших `is_deleted` → обновление изменившихся цен с записью в `price_history`. Товар идентифицируется по `external_id` магазина, а не по названию.

### ADR-6. Оптимизация корзины точным перебором подмножеств магазинов
Магазинов в Лимасоле 5–10, поэтому перебор 2^N подмножеств (не больше 1024) точен и быстр. Фиксированная стоимость магазина (доставка или штраф за поход) естественно исключает «заказ ради одной специи».

### ADR-7. Генерация меню — рандомизированный подбор с оценкой
Строится K случайных дней из допустимых рецептов, каждый оценивается (КБЖУ, бюджет, разнообразие), выбираются 3 лучших непохожих. Генератор реализует стратегию `MenuGenerator` и может быть заменён (ILP, LLM) без изменения API.

Кандидаты отбираются одним SQL-запросом в `catalog` (`RecipeCandidateQuery`: статус, дубли, доступность, кухни, аллергены, исключённые ингредиенты и категории) и целиком загружаются в память. Генератор — чистый код без БД и Spring, со внешним источником случайности: тесты детерминированы, 7 дней на каталоге из тысяч рецептов считаются за десятки миллисекунд (NFR-06). Стоимость блюд — порт `MealCostEstimator`; до фазы 5 цены неизвестны и бюджет не влияет на оценку. Подробности — [docs/domain/meal-planning.md](domain/meal-planning.md).

### ADR-8. Аутентификация REST — JWT (HS256)
`POST /api/v1/auth/login` выдаёт access token, подписанный HMAC-SHA256 (`spring-boot-starter-oauth2-resource-server`, Nimbus). Сервер не хранит состояние: сессий и CSRF нет, токен передаётся в `Authorization: Bearer`. `sub` — id пользователя, `iss` проверяется. Ключ — `SMARTMEAL_JWT_SECRET` (не меньше 32 байт). Если ключ не задан, при старте генерируется случайный: это режим только для локальной разработки, токены после перезапуска недействительны.

Компромиссы: нет серверного logout и отзыва токена до истечения TTL (`smartmeal.security.jwt.ttl`, по умолчанию 24 ч); refresh token не реализован. Для одного пользователя это приемлемо. В SPA (фаза 8) токен храним в памяти, чтобы снизить риск XSS.

### ADR-9. Межмодульные события — Spring Modulith event publication registry (JDBC)
Первое событие — `MealPlanSelected` (planning → shopping). Публикация записывается в таблицу `event_publication` в транзакции, которая меняет состояние (transactional outbox), и помечается завершённой после успешного `@ApplicationModuleListener`. Если слушатель упал или приложение остановилось, событие не теряется и может быть отправлено повторно. Выбран `spring-modulith-starter-jdbc`, а не JPA-вариант: схема создаётся Flyway-миграцией (V6) и не зависит от внутренней сущности Modulith при `ddl-auto: validate`. Слушатели должны быть идемпотентны (доставка at-least-once).

`@ApplicationModuleListener` асинхронный (`@EnableAsync`): слушатель работает после commit, в своей транзакции и в отдельном потоке, поэтому его сбой не влияет на ответ публикующего запроса. Незавершённые публикации отправляются повторно при старте приложения (`spring.modulith.events.republish-outstanding-events-on-restart: true`). Первый слушатель — построение списка покупок в `shopping`: повторная доставка пропускается по уникальному `shopping_list.meal_plan_id`.

## Структура пакетов (целевая)

```
org.smart.meal
├── SmartMealApplication
├── identity      (базовый пакет = публичный API модуля: сервисы, DTO, исключения)
│   ├── domain          сущности, репозитории (internal)
│   ├── infrastructure  конфигурация, адаптеры (internal)
│   └── web             REST-контроллеры, обработчики ошибок (internal)
├── catalog       ├── ...  (import/, dedup/)
├── nutrition
├── planning
├── shopping
├── pricing       ├── ...  (scraper/, sync/, matching/)
├── optimization
├── i18n
├── ai
└── shared        (общие value objects: Money, Quantity, Locale)

planning: domain (агрегат MealPlan, репозиторий), generator (MenuGenerator и оценка дня), infrastructure (PlanningProperties, порт MealCostEstimator), web.
shopping: domain (агрегат ShoppingList, агрегация ShoppingListAggregator, ConvenientQuantity), infrastructure (слушатель MealPlanSelected), web.
```

Правило Spring Modulith: другие модули обращаются только к базовому пакету модуля. Подпакеты — внутренние. Нарушение границ ловит тест `ModularityTests` при сборке.
