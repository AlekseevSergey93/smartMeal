# SmartMeal

Личное приложение для планирования питания в **Лимасоле (Кипр)**.

SmartMeal составляет меню на 1, 3 или 7 дней с учётом цели, КБЖУ, бюджета и кухни. Для каждого дня предлагает до 3 вариантов и позволяет заменить любое блюдо. Показывает пошаговые рецепты и ингредиенты на порцию, считает суммарный список продуктов на период. По ежедневно обновляемым ценам магазинов Лимасола находит самую выгодную закупку, при этом не дробит заказ ради мелочей.

Интерфейс и данные на двух языках: **RU / EN**. Валюта — **EUR**.

## Основной поток

```mermaid
flowchart TD
    U([Пользователь]) --> P[Параметры: дни, приёмы пищи,<br/>цель, КБЖУ, бюджет, кухни, исключения]
    P --> G[planning: генерация до 3 вариантов на день]
    CAT[(catalog: рецепты eda.ru)] --> G
    PR[(pricing: цены магазинов)] -.оценка стоимости.-> G
    G --> V{Выбор варианта /<br/>замена блюда карточками}
    V -- заменить --> G
    V -- выбрать --> S[shopping: суммарный список ингредиентов]
    S --> O[optimization: где дешевле купить<br/>с учётом доставки и min-order]
    PR --> O
    O --> R[Варианты корзины по магазинам + ссылки на товары]
    AI[ai: подсказки по питанию] -.опционально.-> V

    SCH((cron из конфига)) --> SYNC[pricing: синхронизация магазинов<br/>новые / пропавшие / цены и скидки]
    SYNC --> PR
```

## Модули

| Модуль | Назначение |
|---|---|
| `identity` | пользователь, профиль, цель, аллергии, исключения, язык |
| `catalog` | рецепты, ингредиенты, шаги, кухни, категории, импорт и дедупликация |
| `nutrition` | расчёт КБЖУ по ингредиентам (USDA FoodData Central), суточные нормы |
| `planning` | генерация вариантов меню, замена блюда |
| `shopping` | суммарный список ингредиентов на период |
| `pricing` | магазины, товары, цены, скидки, синхронизация, сопоставление товар↔ингредиент |
| `optimization` | выбор набора магазинов и корзины |
| `i18n` | переводы данных RU/EN, перевод греческих названий товаров |
| `ai` | опциональные подсказки (LLM) |

Подробнее — в [docs/architecture.md](docs/architecture.md).

## Стек

- Backend: Java 21, Spring Boot 3.5, Spring Modulith, Spring Data JPA, Flyway, PostgreSQL 17, Redis
- Импорт и парсинг: Jsoup, JSON-LD schema.org/Recipe; USDA FoodData Central для нутриентов
- Frontend: React 19 + TypeScript (Vite), React Router, i18next; тесты — Vitest + Testing Library
- Тесты: JUnit 5, Testcontainers

## Запуск (локально)

```bash
docker compose up -d     # PostgreSQL + Redis
./gradlew :application:bootRun
```

Порты по умолчанию: PostgreSQL 5432, Redis 6379, приложение 8080. Если порты заняты другими проектами, их можно переопределить переменными окружения. Одни и те же переменные читают и `docker-compose.yml`, и `application.yml`:

```bash
export SMARTMEAL_DB_PORT=5442 SMARTMEAL_REDIS_PORT=6389 SMARTMEAL_PORT=8081
docker compose up -d
./gradlew :application:bootRun
```

## Web-клиент

SPA в `web/` (Vite + React + TypeScript, i18next RU/EN). Нужен Node.js 20+. Dev-сервер проксирует `/api` и `/media` на бэкенд (`SMARTMEAL_PORT` или `SMARTMEAL_API_URL`), поэтому CORS не нужен:

```bash
cd web
npm ci
npm run dev        # http://localhost:5173 (порт — SMARTMEAL_WEB_PORT)
npm test           # Vitest + Testing Library
npm run build      # проверка типов и сборка в web/dist
```

Access token хранится только в памяти вкладки, сессию продлевает refresh token в HttpOnly cookie (ADR-8): после перезагрузки страницы вход сохраняется. Cookie помечена `Secure`; Chrome и Firefox принимают её на `http://localhost`, для Safari при локальной разработке запустите бэкенд с `SMARTMEAL_COOKIE_SECURE=false`. Тексты интерфейса — `web/src/i18n/{en,ru}.ts`, данные переводит сервер по `Accept-Language`.

## Аутентификация

REST защищён JWT. Регистрация, вход и чтение каталога доступны без токена, остальное требует `Authorization: Bearer <token>`:

```bash
export SMARTMEAL_JWT_SECRET=$(openssl rand -base64 48)   # без ключа токены не переживают перезапуск
curl -X POST localhost:8080/api/v1/users -H 'Content-Type: application/json' \
  -d '{"email":"me@example.com","password":"secret-password","locale":"ru"}'
curl -c cookies.txt -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"me@example.com","password":"secret-password"}'      # → {"accessToken": "...", ...} + cookie
curl -b cookies.txt -c cookies.txt -X POST localhost:8080/api/v1/auth/refresh   # новый access token (живёт 15 мин)
curl localhost:8080/api/v1/me/daily-target -H "Authorization: Bearer $TOKEN"
```

Профиль, цель, суточная норма, аллергии, исключения и предпочтения — `/api/v1/me/**`, см. [docs/domain/user.md](docs/domain/user.md).

## Планирование меню

```bash
curl -X POST localhost:8080/api/v1/meal-plans -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H 'Accept-Language: ru' -d '{"days": 7}'     # цель, приёмы пищи и кухни — из профиля; можно передать явно
```

До 3 вариантов на день, замена блюда (`…/meals/{m}/alternatives`, `PUT …/meals/{m}`), ручной режим и подтверждение плана (`POST /api/v1/meal-plans/{id}/confirm` → событие `MealPlanSelected`). Параметры генерации — `smartmeal.planning.*` в `application.yml`, подробности и все эндпоинты — [docs/domain/meal-planning.md](docs/domain/meal-planning.md). Бюджет учитывается для блюд с известной стоимостью (см. «Цены магазинов»).

## Список покупок

После подтверждения плана список строится асинхронно (слушатель `MealPlanSelected`): ингредиенты за период суммируются с учётом размера порций и выводятся в удобных единицах, базовые продукты — отдельным блоком «проверьте дома».

```bash
curl "localhost:8080/api/v1/shopping-lists?mealPlanId=$PLAN_ID" -H "Authorization: Bearer $TOKEN"
curl localhost:8080/api/v1/shopping-lists/$LIST_ID -H "Authorization: Bearer $TOKEN" -H 'Accept-Language: ru'
```

Включение и исключение позиций — `PATCH …/items/{itemId}`, подробности — [docs/domain/shopping.md](docs/domain/shopping.md).

Где купить дешевле — 2–3 варианта корзины (набор магазинов не больше `max_stores`, товары и упаковки по каждому магазину, ссылки, экономия относительно «всё в одном магазине»). Считается по запросу из текущих цен и включённых позиций:

```bash
curl localhost:8080/api/v1/shopping-lists/$LIST_ID/cart-options -H "Authorization: Bearer $TOKEN"
```

## Цены магазинов

Цены METRO обновляются ежедневно в 04:00 по умолчанию. У двух филиалов Sklavenitis на Wolt (Katholiki и Ypsonas) отдельные каталоги. Первую синхронизацию каждого филиала запускает администратор вручную. Расписания Wolt по умолчанию выключены.

До записи снимка `smartmeal.pricing.product-filter` исключает непродуктовые категории, алкоголь и детское питание. Перед первым запуском поверх старой БД выполните [проверку и очистку каталога](docs/domain/pricing.md#переход-на-продуктовый-каталог). Для новой БД подготовка не требуется.

Для каждого магазина — снимок, проверка на сбой парсера, diff и история цен. Затем новые товары переводятся и сопоставляются с ингредиентами, а доступность рецептов и стоимость блюд (Redis) пересчитываются.

Админ-эндпоинты (`/api/v1/admin/**`) доступны только администраторам — пользователям с email из `SMARTMEAL_ADMIN_EMAILS` (через запятую; роль попадает в токен при входе):

```bash
SMARTMEAL_ADMIN_EMAILS=me@example.com ./gradlew :application:bootRun
curl -X POST localhost:8080/api/v1/admin/pricing/stores/METRO/sync -H "Authorization: Bearer $TOKEN"   # синхронизировать сейчас
curl "localhost:8080/api/v1/admin/pricing/matches?status=PENDING" -H "Authorization: Bearer $TOKEN"
curl -X PUT localhost:8080/api/v1/admin/pricing/matches/$PRODUCT_ID -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"status": "CONFIRMED", "ingredientCode": "feta"}'
```

Неуверенные сопоставления ждут модерации (`PENDING`). Если Redis недоступен, стоимость блюд считается напрямую из БД (с записью в лог). Источники, алгоритм и настройки `smartmeal.pricing.*` — [docs/domain/pricing.md](docs/domain/pricing.md).

## Импорт рецептов

Импорт выполняется стадиями при старте приложения (по умолчанию выключен). Каждая стадия идемпотентна, её можно перезапускать:

```bash
export FDC_API_KEY=...   # бесплатный ключ: https://fdc.nal.usda.gov/api-key-signup (DEMO_KEY сильно ограничен)
SMARTMEAL_IMPORT_STAGES=CRAWL,PARSE,NUTRIENTS,DEDUP,TRANSLATE,IMAGES \
  ./gradlew :application:bootRun --args='--smartmeal.catalog.import.max-pages=500'
```

Источники по умолчанию — EDA и Allrecipes; Allrecipes включён по подтверждению владельца проекта о наличии письменного разрешения.

| Стадия | Что делает |
|---|---|
| `CRAWL` | читает sitemap, скачивает новые страницы (1 запрос/с) и сохраняет JSON-LD в `raw_recipe`; скачанное повторно не запрашивается |
| `PARSE` / `REPARSE` | разбирает новые / все сырые рецепты: ингредиенты, граммы на порцию, сопоставление, КБЖУ, теги, статус. В логе — доля несопоставленных строк и самые частые из них (кандидаты в алиасы) |
| `NUTRIENTS` | заполняет нутриенты ингредиентов из USDA FDC и пересчитывает рецепты |
| `RECALCULATE` | пересчитывает КБЖУ, теги, аллергены и статусы |
| `DEDUP` | связывает дубли (`duplicate_of`), пограничные пары — в `recipe_duplicate_candidate` |
| `TRANSLATE` | переводит рецепты (до фазы 7 переводчик-заглушка) |
| `IMAGES` | скачивает фото рецептов и шагов в `SMARTMEAL_IMAGES_DIR` (по умолчанию `./data/images`), отдаются по `/media/**` |

REST каталога (публичный): `GET /api/v1/recipes`, `GET /api/v1/recipes/{id}`, `GET /api/v1/recipes/{id}/ingredients?servings=N`, `GET /api/v1/catalog/references`, `GET /api/v1/ingredients?q=` (поиск ингредиентов по коду, названию и алиасам). Язык — заголовок `Accept-Language` (`ru` / `en`).

## Документация

- [docs/vision.md](docs/vision.md) — цель продукта и границы MVP
- [docs/requirements.md](docs/requirements.md) — требования
- [docs/architecture.md](docs/architecture.md) — архитектура и ключевые решения
- [docs/domain/](docs/domain/) — доменная модель по контекстам
- [task.md](task.md) — план работ по фазам
