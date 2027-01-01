# User (контекст Identity)

## Сущности

**`users`**: id, email (уникальный), password_hash (BCrypt), locale (`en` | `ru`), created_at, updated_at.

**`user_profile`**: user_id, sex (`MALE`, `FEMALE`), birth_date, height_cm, weight_kg, activity_level (`SEDENTARY`, `LIGHT`, `MODERATE`, `ACTIVE`, `VERY_ACTIVE`), goal (`LOSE_WEIGHT`, `MAINTAIN`, `GAIN_MASS`). Возраст вычисляется из `birth_date` на дату расчёта.

**`daily_target`**: user_id, kcal, protein, fat, carbs, is_manual. Расчёт см. в [nutrition.md](nutrition.md).

**`user_allergy`**: user_id, allergen (enum `Allergen` каталога).
**`user_excluded_ingredient`**: user_id, ingredient_id (FK на канонический ингредиент; в REST — по `code`).
**`user_excluded_ingredient_category`**: user_id, category — групповое исключение (например, всё `MEAT` или `FISH`).
**`user_preference`** хранит user_id, meals_per_day, max_stores, visit_penalty_eur и wine_tier. Кухни хранятся в `user_preference_cuisine` (user_id, cuisine_code). Пустой список кухонь означает «любая». По умолчанию выбраны 3 приёма пищи, 2 магазина, 3 € за поход и [категория вина](pricing.md#подбор-сухого-вина) `STANDARD`. При обновлении предпочтений без `wineTier` сохраняется прежнее значение. Для исключения блюд с алкоголем из новых меню используется группа ингредиентов `ALCOHOL`.
**`weight_history`**: user_id, date, weight_kg — одна запись на день, повторное изменение в тот же день перезаписывает её.

Все данные пользователя удаляются вместе с ним (`ON DELETE CASCADE`).

## Правила
- Email уникален, пароль от 8 до 100 символов, хранится только хэш.
- Язык задаётся при регистрации (`locale` в теле или `Accept-Language`), меняется отдельно.
- Возраст в профиле — от 14 до 120 лет (границы применимости формулы Mifflin–St Jeor).
- Сохранение профиля записывает вес дня в `weight_history` (если вес изменился) и пересчитывает `daily_target`, если `is_manual = false`.
- Ручное переопределение задаёт все четыре значения сразу и ставит `is_manual = true`. Сброс пересчитывает норму по профилю; если профиля нет, норма удаляется.
- Исключённые ингредиенты заменяются целиком; при неизвестном коде запрос отклоняется без изменений.
- Данные для входа в интернет-магазины в MVP **не хранятся**: заказ делается по ссылкам.

## Аутентификация
JWT (HS256), см. ADR-8 в [architecture.md](../architecture.md). `POST /api/v1/auth/login` → `accessToken` (15 мин) в теле и refresh token в HttpOnly cookie `smartmeal_refresh`; далее заголовок `Authorization: Bearer <token>`. `POST /api/v1/auth/refresh` (по cookie) выдаёт новый access token и ротирует refresh token, `POST /api/v1/auth/logout` завершает сессию. `sub` токена — id пользователя.

**`refresh_token`**: id, user_id, family_id (один вход), token_hash (SHA-256), created_at, expires_at, revoked_at, replaced_by (преемник при ротации).

## Публичный API для других модулей
`UserPlanningQuery.get(userId)` → `UserPlanningProfile`: язык, суточная норма (может отсутствовать) и признак ручной нормы, аллергены, id исключённых ингредиентов, исключённые категории ингредиентов, кухни, приёмов пищи в день, `max_stores`, `visit_penalty_eur`. Если предпочтения не сохранены, возвращаются значения по умолчанию. Используется planning (фаза 3), а позже shopping и optimization.

## REST (`/api/v1/me/**`, требует токен)

| Метод и путь | Назначение |
|---|---|
| `GET /me` | аккаунт: id, email, locale |
| `PUT /me/locale` | смена языка (`en` / `ru`) |
| `GET`, `PUT /me/profile` | профиль и цель; `PUT` пересчитывает норму |
| `GET /me/weight-history` | история веса |
| `GET`, `PUT /me/daily-target` | суточная норма; `PUT` — ручное переопределение |
| `DELETE /me/daily-target/override` | сброс ручной нормы |
| `GET`, `PUT /me/allergies` | аллергены |
| `GET`, `PUT /me/excluded-ingredients` | исключённые ингредиенты по коду; имена — по `Accept-Language`. Коды для выбора — публичный поиск `GET /api/v1/ingredients?q=` |
| `GET`, `PUT /me/excluded-ingredient-categories` | исключённые категории ингредиентов; названия — в `GET /api/v1/catalog/references` (`ingredientCategories`) |
| `GET`, `PUT /me/preferences` | кухни, приёмов пищи в день, `max_stores` (1–5, по умолчанию 2), `visit_penalty_eur` |
