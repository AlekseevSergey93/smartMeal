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
    OPT --> SH & PR & ID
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
    U->>OPT: GetCartOptions(список)
    OPT->>SH: позиции к покупке
    OPT->>PR: магазины и товары (эффективные цены, фасовка)
    OPT-->>U: 2–3 варианта корзины
    Note over PR: по cron: ScrapeCompleted → PricesUpdated → пересчёт оценок стоимости блюд
```

## Технологии

| Область | Выбор |
|---|---|
| Язык / платформа | Java 21, Spring Boot 3.5, Spring Modulith |
| Хранилище | PostgreSQL 17 (+ `pg_trgm` для дедупликации), Flyway |
| События | Spring Modulith events, registry в PostgreSQL (`spring-modulith-starter-jdbc`) |
| Кэш | Redis (стоимость порций блюд); переводы — таблица `translation_cache` в PostgreSQL |
| Расписание | Spring `SchedulingConfigurer`, ShedLock, ночная очередь Wolt в PostgreSQL |
| Парсинг | Jsoup (HTML, sitemap), JSON-LD schema.org/Recipe; Playwright — только если понадобится для магазинов (фаза 5) |
| Картинки | локальное хранилище / MinIO |
| LLM | Claude API через порт `AiAdvisor` |
| Frontend | React + TypeScript (Vite), React Router, i18next; Vitest + Testing Library. Dev-сервер проксирует `/api` и `/media` на бэкенд — CORS не включаем |
| Тесты | JUnit 5, Testcontainers, Spring Modulith `ApplicationModuleTest` |

## Ключевые решения

### ADR-1. Модульный монолит вместо микросервисов
Один разработчик и один пользователь. Границы модулей проверяются тестом Spring Modulith, поэтому деградация в «большой ком» ловится на сборке.

### ADR-2. Переводы в `*_i18n` таблицах
Сущность хранит стабильный английский `code`, переводы лежат в `<entity>_i18n(entity_id, locale, ...)`. Новый язык добавляется строками, без миграций схемы. Переводы выполняются один раз при импорте и кэшируются по хэшу исходного текста. Статичные тексты интерфейса переводятся на фронтенде.

### ADR-3. КБЖУ считаем сами по USDA FoodData Central
Данные источников рецептов неоднородны, поэтому КБЖУ блюда = Σ(граммы ингредиента × нутриенты на 100 г). Значение источника хранится для сверки: при расхождении больше 25% рецепт уходит в ручную проверку.

### ADR-4. Импорт рецептов: JSON-LD + staging + межъязыковая дедупликация
У Еды и Allrecipes отдельные реализации `RecipeSourceParser` с общим разбором schema.org/Recipe. В `raw_recipe` сохраняется JSON-LD-узел рецепта (не весь HTML: страница eda.ru весит ~650 КБ), этого достаточно для повторного разбора без обхода сайта. Дедупликация идёт после сопоставления ингредиентов с каноническими кодами: trigram-сходство названий (EN, а до перевода — общий язык пары) и Jaccard по кодам ингредиентов.

Проверено при реализации (12.2026):
- eda.ru переехал на `eda.rambler.ru`, отдаёт статический HTML с JSON-LD (Recipe внутри `@graph`). Карты `map_RecipePagesGroup_*.xml.gz` содержат около 58 тыс. адресов. Доступность фото зависит от рецепта.
- allrecipes.com в `robots.txt` и условиях использования запрещает автоматический скрапинг, создание датасетов и использование контента с LLM без письменного разрешения. Владелец проекта подтвердил наличие письменного разрешения; поэтому `ALLRECIPES` включён в `smartmeal.catalog.import.sources` по умолчанию.

В режиме `PILOT` каждый источник самостоятельно сохраняет рецепт после загрузки страницы. Блокировка PostgreSQL на время сетевой стадии исключает одновременную работу двух экземпляров с одним источником. Лимит запросов общий для сайта и его изображений. Ответы 401/402/403 останавливают источник, а при 429 срок паузы записывается в БД. [Эксперимент с Zendriver](../tools/recipe-browser/README.md) изолирован от импорта.

Импорт запускается стадиями (`smartmeal.catalog.import.stages`), каждая идемпотентна: `CRAWL → PARSE → NUTRIENTS → DEDUP → TRANSLATE → IMAGES` (+ `REPARSE`, `RECALCULATE`). Сопоставление ингредиентов и перевод до фазы 7 работают на временных реализациях: словарь с алиасами и `MachineTranslator`, который ничего не переводит (API отдаёт текст на языке источника, поле `locale` в ответе это показывает).

### ADR-5. Синхронизация цен: snapshot + set-based diff + история
Скраперы применяют `ProductImportFilter` при обходе каталога. Синхронизация повторяет проверку перед удалением дублей по `external_id` внутри магазина. В `store_product_snapshot` остаётся только допущенный ассортимент. Затем в одной транзакции проходят проверка полноты, вставка новых и восстановление вернувшихся товаров, пометка пропавших `is_deleted` и обновление изменившихся цен с записью в `price_history`. При переходе со старого каталога [очистка](domain/pricing.md#переход-на-продуктовый-каталог) выполняется отдельно до синхронизации, порог защиты сохраняется.

### ADR-6. Оптимизация корзины точным перебором подмножеств магазинов
Магазинов в Лимасоле 5–10, поэтому перебор 2^N подмножеств (не больше 1024) точен и быстр. Фиксированная стоимость магазина (доставка или штраф за поход) естественно исключает «заказ ради одной специи».

Варианты считаются **по запросу** (`GET /api/v1/shopping-lists/{id}/cart-options`), а не по событию `ShoppingListBuilt` с сохранённой read-model: цены меняются ежедневно, пользователь включает и исключает позиции, сохранённый результат быстро устаревал бы, а пересчёт укладывается в миллисекунды. Оптимизатор (`CartOptimizer`) — чистый код без БД и Spring, как генератор меню. Подробности — [docs/domain/shopping.md](domain/shopping.md).

### ADR-7. Генерация меню — рандомизированный подбор с оценкой
Строится K случайных дней из допустимых рецептов, каждый оценивается (КБЖУ, бюджет, разнообразие), выбираются 3 лучших непохожих. Генератор реализует стратегию `MenuGenerator` и может быть заменён (ILP, LLM) без изменения API.

Кандидаты отбираются одним SQL-запросом в `catalog` (`RecipeCandidateQuery`: статус, дубли, доступность, кухни, аллергены, исключённые ингредиенты и категории) и целиком загружаются в память. Генератор — чистый код без БД и Spring, со внешним источником случайности: тесты детерминированы, 7 дней на каталоге из тысяч рецептов считаются за десятки миллисекунд (NFR-06). Стоимость блюд — порт `MealCostEstimator` (реализация `PricingMealCostEstimator` поверх `pricing.RecipeCostQuery`); бюджет входит в оценку дня по блюдам с известной стоимостью. Подробности — [docs/domain/meal-planning.md](domain/meal-planning.md).

### ADR-8. Аутентификация REST — JWT (HS256)
Роли: в токене claim `roles` (`USER`, `ADMIN`), `/api/v1/admin/**` требует `ADMIN`. Администраторы задаются списком email в `smartmeal.security.admin-emails`; роль вычисляется при входе и при каждом обновлении токена, поэтому хранить её в БД пока не нужно. Когда понадобится назначать администраторов из интерфейса, роль переедет в `users`.

`POST /api/v1/auth/login` выдаёт access token, подписанный HMAC-SHA256 (`spring-boot-starter-oauth2-resource-server`, Nimbus). Сервер не хранит состояние: сессий и CSRF нет, токен передаётся в `Authorization: Bearer`. `sub` — id пользователя, `iss` проверяется. Ключ — `SMARTMEAL_JWT_SECRET` (не меньше 32 байт). Если ключ не задан, при старте генерируется случайный: это режим только для локальной разработки, токены после перезапуска недействительны.

**Refresh token (фаза 8).** Access token живёт 15 минут (`smartmeal.security.jwt.ttl`) и хранится в SPA только в памяти (`AuthContext`), чтобы снизить риск XSS. Сессию продлевает refresh token:
- Хранится в cookie `smartmeal_refresh` с атрибутами `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`: JavaScript её не видит, браузер отправляет её только на эндпоинты аутентификации.
- `POST /api/v1/auth/refresh` выдаёт новый access token и **ротирует** refresh token. Использованный токен отзывается и ссылается на преемника (`replaced_by`).
- В таблице `refresh_token` (V9) лежит SHA-256 хэш, а не сам токен. Все токены одного входа объединены `family_id`.
- **Повторное использование** отозванного токена означает утечку: отзывается вся цепочка (family), входить заново придётся и злоумышленнику, и владельцу. Исключение — окно `reuse-interval` (10 с) сразу после ротации. Это честная гонка двух вкладок, им выдаётся параллельный токен той же цепочки. Внутри вкладки обновление single-flight. Строка блокируется `SELECT … FOR UPDATE`, поэтому параллельные обновления сериализуются.
- `POST /api/v1/auth/logout` отзывает цепочку и удаляет cookie. Просроченные токены пользователя удаляются при входе.
- TTL сессии без активности — 30 дней (`smartmeal.security.refresh.ttl`), каждое обновление продлевает его.
- SPA при загрузке страницы восстанавливает сессию через refresh. На 401 она один раз обновляет токен и повторяет запрос; если обновить не удалось, предлагает войти снова.

CSRF-защита не включена. Запросы к API аутентифицируются заголовком, а не cookie. Единственная cookie — `SameSite=Strict`, и она ограничена `/api/v1/auth`, так что чужой сайт не заставит браузер её отправить. Без CORS он не прочитал бы и ответ с access token.

`Secure` отключается только для локального HTTP в браузерах, которые не считают `localhost` безопасным (Safari): `SMARTMEAL_COOKIE_SECURE=false`.

Компромиссы:
- Access token до истечения 15 минут не отзывается: logout отзывает только refresh. Для одного пользователя этого достаточно.
- Клиенты на curl по-прежнему получают access token в теле ответа. Чтобы обновлять токен из curl, нужна cookie-jar (`-c`/`-b`).

### ADR-9. Межмодульные события — Spring Modulith event publication registry (JDBC)
Первое событие — `MealPlanSelected` (planning → shopping). Публикация записывается в таблицу `event_publication` в транзакции, которая меняет состояние (transactional outbox), и помечается завершённой после успешного `@ApplicationModuleListener`. Если слушатель упал или приложение остановилось, событие не теряется и может быть отправлено повторно. Выбран `spring-modulith-starter-jdbc`, а не JPA-вариант: схема создаётся Flyway-миграцией (V6) и не зависит от внутренней сущности Modulith при `ddl-auto: validate`. Слушатели должны быть идемпотентны (доставка at-least-once).

`@ApplicationModuleListener` асинхронный (`@EnableAsync`): слушатель работает после commit, в своей транзакции и в отдельном потоке, поэтому его сбой не влияет на ответ публикующего запроса. Незавершённые публикации отправляются повторно при старте приложения (`spring.modulith.events.republish-outstanding-events-on-restart: true`). Первый слушатель — построение списка покупок в `shopping`: повторная доставка пропускается по уникальному `shopping_list.meal_plan_id`.

### ADR-10. Источники цен в Лимасоле
Проверка магазинов Лимасола (12.2026) показала, что полного онлайн-каталога с ценами по магазину, доступного для скрапинга, почти ни у кого нет:
- METRO отдаёт ~1700 товаров с акциями во встроенном JSON;
- Alphamega владелец разрешил парсить их сайт, не смотря на ограничения robots.txt так как информация для личного пользования;
- у Sklavenitis есть отдельные каталоги Katholiki и Ypsonas на Wolt. Для Papantoniou и Lidl источник цен пока не подключён.

Решение:
- METRO — один магазин типа `OFFLINE` с общим каталогом акций.
- Каждая из [53 витрин Wolt](wolt-limassol-grocery.md) — отдельный магазин типа `ONLINE`. При старте `StoreScraperRegistry` создаёт скраперы по `store.code` и `store.wolt_slug`. Планировщик и ручной API используют один реестр. Два METRO Express имеют собственные каталоги, независимые от прямого METRO.
- Защиту от ботов обходим. `robots.txt` по решению владельца (личное использование), ограничение частоты запросов соблюдаем.

Оптимизатор сравнивает только включённые магазины. По умолчанию это METRO и две онлайн-витрины Sklavenitis. Цена, наличие и минимальный заказ привязаны к филиалу. Сумма корзины Wolt включает товары, а интерфейс отдельно указывает, что доставка и сервисные сборы исключены.

За прямой METRO отвечает `StoreSyncJob`, за [ночную очередь Wolt](domain/pricing.md#ночная-очередь-wolt) отвечает `WoltSyncJob`. Время определяется по `Asia/Nicosia`. Блокировки ShedLock защищают обработку очереди в каждом окне и запуск отдельного магазина. Блокировка строки `wolt_source_state` сериализует HTTP-запросы всех витрин, в том числе ручные, между процессами. Попытка ночной выгрузки хранится в `scrape_run` и завершается в транзакции обновления каталога.

### ADR-11. Стоимость блюд в Redis, производные значения пересчитываются по событию
Стоимость порции нужна генератору меню для тысяч рецептов за запрос (NFR-06), а меняется только после синхронизации цен. Поэтому `PricesUpdated` запускает:
- перевод и сопоставление новых товаров;
- пересчёт `availability_score` (UPDATE в catalog через его публичный `RecipeAvailabilityService`);
- пересчёт стоимостей с полной заменой Redis-хэша через `RENAME`.

Зависимость направлена `pricing → catalog`: catalog ничего не знает о ценах. Обогащение и пересчёт сериализованы блокировкой в JVM, иначе параллельные запуски ловят deadlock на одних и тех же строках. Этого достаточно для одного экземпляра (ADR-1).

Если Redis недоступен или кэш пуст, стоимость считается напрямую из БД (медленнее), это пишется в лог; таймауты Redis — 500 мс, чтобы запрос не зависал на подключении.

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
optimization: domain (CartOptimizer — перебор наборов магазинов, PackSelector — подбор упаковок, CartOption, StoreCart), web.
pricing: domain (Store, StoreProduct, ScrapeRun, Pack, PackParser, EffectivePrice), scraper (StoreScraper, METRO, Wolt, HTTP-клиент), sync (StoreSyncService, SQL-шаги, SanityCheck, StoreSyncJob, WoltSyncJob, WoltQueue, ShedLock, PricingProperties), matching (ProductMatcher, ProductEnrichmentService, заглушка ProductClassifier), cost (расчёт цены ингредиента и стоимости порции, кэш в Redis, пересчёт по PricesUpdated), web (модерация сопоставлений).
```

Правило Spring Modulith: другие модули обращаются только к базовому пакету модуля. Подпакеты — внутренние. Нарушение границ ловит тест `ModularityTests` при сборке.
