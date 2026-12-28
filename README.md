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
docker compose up -d --wait     # PostgreSQL + Redis
./gradlew :application:bootRun
```

PostgreSQL и Redis доступны с хоста по адресам `127.0.0.1:5432` и `127.0.0.1:6379`. После перезапуска Docker оба сервиса поднимутся автоматически. Если вы остановили их вручную, запустите их снова командой `docker compose up -d --wait`. Так работает [политика Docker `unless-stopped`](https://docs.docker.com/engine/containers/start-containers-automatically/).

Приложение по умолчанию слушает порт 8080. Если порты заняты другими проектами, переопределите их переменными окружения. Одни и те же переменные читают `docker-compose.yml` и `application.yml`.

```bash
export SMARTMEAL_DB_PORT=5442 SMARTMEAL_REDIS_PORT=6389 SMARTMEAL_PORT=8081
docker compose up -d --wait
./gradlew :application:bootRun
```

## Сервер и автоматическое обновление

[Инструкция для smartmeal.io](docs/vps.md) описывает подготовку Ubuntu, вход по SSH-ключу, перенос PostgreSQL и обложек, DNS и HTTPS, ночные задания и восстановление. Для VPS используется [отдельный Compose](compose.vps.yml). [GitHub Actions](.github/workflows/smartmeal.yml) проверяет сборки и публикует образы из `main`. После настройки таймера сервер сам получает проверенный выпуск. Первое переключение с Mac выполняется вручную, чтобы не запустить две ночные очереди.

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

В профиле можно ограничить закупку 1–5 магазинами, по умолчанию выбрано 2. Для каждого лимита приложение показывает вариант с максимальным числом позиций и наименьшей суммой. Одинаковые варианты объединяются. Для пропусков указаны причины и возможные магазины. Экономия считается на одинаковом наборе позиций относительно покупки в одном магазине. Если поиск остановлен по времени, интерфейс предупреждает об этом.

```bash
curl localhost:8080/api/v1/shopping-lists/$LIST_ID/cart-options -H "Authorization: Bearer $TOKEN"
```

## Цены магазинов

В реестре есть прямой источник METRO и [53 витрины Wolt](docs/wolt-limassol-grocery.md). На новой БД включены METRO и 25 крупнейших витрин: [12 витрин пилота](docs/domain/pricing.md#пилот-12-витрин-wolt) и ещё 13 из фазы 17 (миграция V25). Остальные 28 витрин отключены до фазы 18. У каждого магазина свой каталог и история цен. Оба METRO Express работают отдельно от прямого METRO.

На [VDS после переключения](docs/vps.md#7-переключение-ночных-задач-и-cicd) прямой METRO обновляется в 04:00 по Кипру. Основная выгрузка [витрин Wolt](docs/domain/pricing.md#ночная-очередь-wolt) идёт с 00:00 до 05:00, повторы с 06:00 до 06:30, очистка статистики в 06:45 (`Asia/Nicosia`). При старте в пределах окна приложение продолжит работу автоматически. При локальном запуске через Gradle или Compose все три расписания по умолчанию отключены. Администратор может запустить синхронизацию вручную.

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
curl -X POST localhost:8080/api/v1/admin/pricing/matches/rematch -H "Authorization: Bearer $TOKEN"     # после изменения словаря
```

Неуверенные сопоставления ждут модерации (`PENDING`). Если Redis недоступен, стоимость блюд считается напрямую из БД (с записью в лог). Источники, алгоритм и настройки `smartmeal.pricing.*` — [docs/domain/pricing.md](docs/domain/pricing.md).

## Импорт рецептов

Импорт выключен по умолчанию. Стадии запускаются один раз при старте приложения. Рецепты остаются в PostgreSQL (`recipe`), исходный JSON-LD сохраняется в `raw_recipe`. Данные PostgreSQL находятся в томе Compose `postgres_data`. Обычный перезапуск сохраняет их. Команда `docker compose down -v` удаляет том.

Для стадии `IMAGES` и тестов обработки фотографий нужна системная libwebp. На macOS установите `brew install webp`, на Ubuntu — `sudo apt-get install libwebp7`. В серверном образе библиотека уже есть. [Фоновая обработка на VDS и наблюдение за очередью](docs/vps.md#обложки-рецептов).

### Пилотная партия

[Результаты пилота 17 декабря 2026 года](docs/recipe-pilot.md) включают статистику импорта, проверку фотографий и сравнение HTTP с Zendriver.

Из корня проекта можно запустить импорт Еды с лимитом в 200 **новых успешно разобранных рецептов**. Отдельный процесс займёт свободный локальный порт и завершится после импорта.

```bash
SMARTMEAL_IMPORT_STAGES=PILOT,DEDUP,IMAGES \
  sh gradlew :application:bootRun --args='--server.address=127.0.0.1 --server.port=0 --smartmeal.catalog.import.exit-on-completion=true --smartmeal.catalog.import.sources=EDA_RU --smartmeal.catalog.import.pilot-id=pilot-1 --smartmeal.catalog.import.max-pages=200'
```

- Пара `source` и `pilot-id` задаёт партию. Повторный запуск с тем же идентификатором продолжает её до указанного размера. После завершения `PILOT` пропускает даже чтение карты сайта. Для следующей партии задайте новый идентификатор.
- `IMAGES` конвертирует локальные обложки и скачивает недостающие. За один запуск обрабатывается до `max-images` файлов (по умолчанию 500). После сохранения пути в БД заменённые исходники удаляются, если на них нет других ссылок. Скачанные фото сохраняются только в WebP. Фото шагов по умолчанию выключены. Заглушки `no_img.jpg` пропускаются.
- Файлы лежат отдельно от БД в `SMARTMEAL_IMAGES_DIR`. Значение по умолчанию `./data/images` отсчитывается от рабочей директории процесса, для Gradle `bootRun` это `application/data/images`. При разных способах запуска задайте один абсолютный путь и сохраняйте его вместе с резервной копией БД.
- В конце проверьте `Stopped sources`, распределение статусов, HTTP-коды и отчёт о фотографиях в логе. При `exit-on-completion=true` процесс возвращает 0 при штатном завершении, 1 при общей ошибке стадии и 2 при остановке источника. `PARSED` означает, что рецепт записан в каталог. Для автоматического подбора меню важен статус `ACTIVE`.

### Паузы и обработка ошибок

Один источник выполняет один запрос за раз, включая карты сайта, страницы, перенаправления и фото. После ответа до следующего запроса проходит минимум случайный интервал 1000–3000 мс плюс 0–500 мс (`smartmeal.catalog.import.request-delay.min`, `max`, `jitter`). Если задан прежний параметр `request-interval`, он заменяет оба слагаемых фиксированной паузой. Настраивайте интервалы с учётом условий источника.

При 429 загрузчик учитывает `Retry-After` в секундах или в формате HTTP-даты. Без корректного заголовка пауза составляет 15 минут, затем 60 минут. Таблица `catalog_source_pause` сохраняет срок при перезапуске. Третий подряд 429, любой 401/402/403 или пять подряд непригодных страниц останавливают обработку источника в этом запуске. При 5xx и сетевых ошибках выполняется до трёх попыток с возрастающими задержками.

[Сравнение Zendriver и HTTP](tools/recipe-browser/README.md) запускается отдельно и не записывает данные в БД.

### Стадии импорта

| Стадия | Что делает |
|---|---|
| `PILOT` | Сохраняет JSON-LD и сразу разбирает каждый рецепт до достижения цели партии |
| `CRAWL` | Загружает только исходные данные. `max-pages` ограничивает число попыток за запуск для каждого источника |
| `PARSE` / `REPARSE` | Разбирает новые / все сохранённые данные выбранных источников, сопоставляет ингредиенты, рассчитывает граммы на порцию, КБЖУ, теги и статус |
| `MATCHING_REPORT` | Сопоставляет ингредиенты всех скачанных рецептов так же, как `PARSE`, но не меняет каталог. Записывает несопоставленные названия в `unmatched-ingredients-<время>.csv` (`name,lines,recipes,example`) в каталог `SMARTMEAL_REPORT_DIR` (по умолчанию `./data/reports`) |
| `NUTRIENTS` | Заполняет нутриенты из USDA FDC и пересчитывает рецепты. Для больших объёмов нужен [ключ FDC_API_KEY](https://fdc.nal.usda.gov/api-key-signup) |
| `RECALCULATE` | Пересчитывает КБЖУ, теги, аллергены и статусы |
| `DEDUP` | Связывает дубли по всему каталогу через `duplicate_of`, пограничные пары попадают в `recipe_duplicate_candidate` |
| `TRANSLATE` | Переводит рецепты (до фазы 7 переводчик-заглушка) |
| `IMAGES` | Загружает недостающие обложки для выдачи по `/media/**`. Настройки `images.main=true`, `images.steps=false` в разделе `smartmeal.catalog.import` |

REST каталога (публичный): `GET /api/v1/recipes`, `GET /api/v1/recipes/{id}`, `GET /api/v1/recipes/{id}/ingredients?servings=N`, `GET /api/v1/catalog/references`, `GET /api/v1/ingredients?q=` (поиск ингредиентов по коду, названию и алиасам). Язык — заголовок `Accept-Language` (`ru` / `en`).

## Публичный каталог

SmartMeal генерирует статические страницы рецептов на русском и английском языках. Цель первой публикации — 30 000 блюд с обложками и полными переводами, по одной странице на каждом языке. [Проверка выборки](docs/publication.md#проверка-выборки) покажет, сколько пар можно подготовить. Сборка `npm run build` в `web/` создаёт клиент и генератор. Публикация запускается отдельно. Реклама и сбор статистики по умолчанию выключены.

[Спецификация фазы 27](docs/publication.md) · [Макеты и рекламные места](docs/publication.md#макеты-страниц) · [Локальная проверка](docs/publication.md#локальная-проверка) · [Выпуск на VDS](docs/publication.md#первая-партия-на-vds) · [Откат](docs/publication.md#обновление-и-откат)

## Документация

- [docs/vision.md](docs/vision.md) — цель продукта и границы MVP
- [docs/requirements.md](docs/requirements.md) — требования
- [docs/architecture.md](docs/architecture.md) — архитектура и ключевые решения
- [docs/domain/](docs/domain/) — доменная модель по контекстам
- [task.md](task.md) — план работ по фазам
