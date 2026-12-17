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

    SCH((cron и ночная очередь)) --> SYNC[pricing: синхронизация магазинов<br/>новые / пропавшие / цены и скидки]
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

## Мониторинг

[Запуск мониторинга и настройка Telegram](docs/monitoring.md) описывают Compose с приложением, PostgreSQL, Redis, Prometheus, Node Exporter и Grafana. Для локального запуска через Gradle порт Actuator по умолчанию равен `127.0.0.1:9091`. Критические уведомления включаются после задания `SMARTMEAL_TELEGRAM_CHAT_ID`. Секреты хранятся локально.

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

В реестре есть прямой источник METRO и [53 витрины Wolt](docs/wolt-limassol-grocery.md). На новой БД включены METRO и два филиала Sklavenitis (Katholiki и Ypsonas). Миграция V12 сохраняет настройки существующих магазинов. Ещё 51 витрина отключена до поэтапного запуска, включая оба METRO Express. У каждого магазина свой каталог и история цен.

Прямой METRO обновляется независимо в 04:00 по Кипру. Оба Sklavenitis по умолчанию входят в [ночную очередь Wolt](docs/domain/pricing.md#ночная-очередь-wolt). Основная выгрузка идёт с 00:00 до 05:00, повторы с 06:00 до 06:30 (`Asia/Nicosia`). При старте в пределах окна приложение продолжит работу автоматически. Для ручного режима задайте `SMARTMEAL_WOLT_SCHEDULING_ENABLED=false` или `smartmeal.pricing.wolt-scheduling-enabled: false`. Администратор может запустить синхронизацию вручную в любое время суток.

Все витрины Wolt делят лимит запросов и паузы после 429. HTTP 401/403 останавливает источник до [ручной разблокировки администратором](docs/domain/pricing.md#нагрузка-и-остановка-wolt).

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

Импорт выключен по умолчанию. Стадии запускаются один раз при старте приложения. Рецепты остаются в PostgreSQL (`recipe`), исходный JSON-LD сохраняется в `raw_recipe`. Данные PostgreSQL находятся в томе Compose `postgres_data`. Обычный перезапуск сохраняет их. Команда `docker compose down -v` удаляет том.

### Пилотная партия

[Результаты пилота 17 декабря 2026 года](docs/recipe-pilot.md) включают статистику импорта, проверку фотографий и сравнение HTTP с Zendriver.

Из корня проекта можно запустить импорт Еды с лимитом в 200 **новых успешно разобранных рецептов**. Отдельный процесс займёт свободный локальный порт и завершится после импорта.

```bash
SMARTMEAL_IMPORT_STAGES=PILOT,DEDUP,IMAGES \
  sh gradlew :application:bootRun --args='--server.address=127.0.0.1 --server.port=0 --smartmeal.catalog.import.exit-on-completion=true --smartmeal.catalog.import.sources=EDA_RU --smartmeal.catalog.import.pilot-id=pilot-1 --smartmeal.catalog.import.max-pages=200'
```

- Пара `source` и `pilot-id` задаёт партию. Повторный запуск с тем же идентификатором продолжает её до указанного размера. После завершения `PILOT` пропускает даже чтение карты сайта. Для следующей партии задайте новый идентификатор.
- При запуске двух источников (`--smartmeal.catalog.import.sources=EDA_RU,ALLRECIPES`, значение по умолчанию) каждый получает собственный лимит и обрабатывается независимо. Доступ к Allrecipes требует письменного разрешения, которое владелец проекта подтвердил в ADR-4. При отказе в доступе возобновляйте онлайн-импорт после согласования условий с источником.
- `IMAGES` обрабатывает и прежние рецепты выбранного источника без обложки, до `max-images` рецептов за запуск (по умолчанию 500). Для дозагрузки достаточно запустить только эту стадию. Фото шагов по умолчанию выключены. Сами шаги и исходный JSON-LD сохраняются. Заглушки `no_img.jpg` пропускаются.
- Файлы лежат отдельно от БД в `SMARTMEAL_IMAGES_DIR`. Значение по умолчанию `./data/images` отсчитывается от рабочей директории процесса, для Gradle `bootRun` это `application/data/images`. При разных способах запуска задайте один абсолютный путь и сохраняйте его вместе с резервной копией БД.
- В конце проверьте `Stopped sources`, распределение статусов, HTTP-коды и отчёт о фотографиях в логе. Отказ одного источника позволяет второму завершить работу. При `exit-on-completion=true` процесс возвращает 0 при штатном завершении, 1 при общей ошибке стадии и 2 при остановке отдельного источника. `PARSED` означает, что рецепт записан в каталог. Для автоматического подбора меню важен статус `ACTIVE`.

### Паузы и обработка ошибок

Один источник выполняет один запрос за раз, включая карты сайта, страницы, перенаправления и фото. После ответа до следующего запроса проходит минимум случайный интервал 1000–3000 мс плюс 0–500 мс (`smartmeal.catalog.import.request-delay.min`, `max`, `jitter`). Если задан прежний параметр `request-interval`, он заменяет оба слагаемых фиксированной паузой. Настраивайте интервалы с учётом условий источника.

При 429 загрузчик учитывает `Retry-After` в секундах или в формате HTTP-даты. Без корректного заголовка пауза составляет 15 минут, затем 60 минут. Таблица `catalog_source_pause` сохраняет срок при перезапуске. Третий подряд 429, любой 401/402/403 или пять подряд непригодных страниц останавливают обработку источника в этом запуске. При 5xx и сетевых ошибках выполняется до трёх попыток с возрастающими задержками.

### Локальные файлы Allrecipes

Для импорта предоставленных HTML или JSON-LD укажите каталог с файлами вида `228823-quick-beef-stir-fry.html`, `.json` или `.jsonld`. Один файл соответствует одному рецепту, его имя задаёт исходный URL `https://www.allrecipes.com/recipe/228823/quick-beef-stir-fry/`. В этом режиме парсер Allrecipes читает только локальные файлы, сетевые запросы за фотографиями отключены.

```bash
SMARTMEAL_IMPORT_STAGES=PILOT,DEDUP \
  sh gradlew :application:bootRun --args='--server.address=127.0.0.1 --server.port=0 --smartmeal.catalog.import.exit-on-completion=true --smartmeal.catalog.import.sources=ALLRECIPES --smartmeal.catalog.import.allrecipes-dir=/absolute/path/to/recipes --smartmeal.catalog.import.pilot-id=pilot-1'
```

[Сравнение Zendriver и HTTP](tools/recipe-browser/README.md) запускается отдельно и не записывает данные в БД.

### Стадии импорта

| Стадия | Что делает |
|---|---|
| `PILOT` | Сохраняет JSON-LD и сразу разбирает каждый рецепт до достижения цели партии |
| `CRAWL` | Загружает только исходные данные. `max-pages` ограничивает число попыток за запуск для каждого источника |
| `PARSE` / `REPARSE` | Разбирает новые / все сохранённые данные выбранных источников, сопоставляет ингредиенты, рассчитывает граммы на порцию, КБЖУ, теги и статус |
| `NUTRIENTS` | Заполняет нутриенты из USDA FDC и пересчитывает рецепты. Для больших объёмов нужен [ключ FDC_API_KEY](https://fdc.nal.usda.gov/api-key-signup) |
| `RECALCULATE` | Пересчитывает КБЖУ, теги, аллергены и статусы |
| `DEDUP` | Связывает дубли по всему каталогу через `duplicate_of`, пограничные пары попадают в `recipe_duplicate_candidate` |
| `TRANSLATE` | Переводит рецепты (до фазы 7 переводчик-заглушка) |
| `IMAGES` | Загружает недостающие обложки для выдачи по `/media/**`. Настройки `images.main=true`, `images.steps=false` в разделе `smartmeal.catalog.import` |

REST каталога (публичный): `GET /api/v1/recipes`, `GET /api/v1/recipes/{id}`, `GET /api/v1/recipes/{id}/ingredients?servings=N`, `GET /api/v1/catalog/references`, `GET /api/v1/ingredients?q=` (поиск ингредиентов по коду, названию и алиасам). Язык — заголовок `Accept-Language` (`ru` / `en`).

## Документация

- [docs/vision.md](docs/vision.md) — цель продукта и границы MVP
- [docs/requirements.md](docs/requirements.md) — требования
- [docs/architecture.md](docs/architecture.md) — архитектура и ключевые решения
- [docs/domain/](docs/domain/) — доменная модель по контекстам
- [task.md](task.md) — план работ по фазам
