# User (контекст Identity)

## Сущности

**`users`**: id, email (уникальный), password_hash (BCrypt), locale (`en` | `ru`), created_at, updated_at.

**`user_profile`**: user_id, sex, birth_date, height_cm, weight_kg, activity_level (`SEDENTARY`, `LIGHT`, `MODERATE`, `ACTIVE`, `VERY_ACTIVE`), goal (`LOSE_WEIGHT`, `MAINTAIN`, `GAIN_MASS`).

**`daily_target`**: user_id, kcal, protein, fat, carbs, is_manual. Расчёт см. в [nutrition.md](nutrition.md).

**`user_allergy`**: user_id, allergen.
**`user_excluded_ingredient`**: user_id, ingredient_id.
**`user_preference`**: user_id, cuisines, meals_per_day, max_stores, visit_penalty_eur.
**`weight_history`**: user_id, date, weight_kg.

## Правила
- Email уникален, пароль от 8 до 100 символов, хранится только хэш.
- Изменение веса, профиля или цели пересчитывает `daily_target`, если `is_manual = false`.
- Данные для входа в интернет-магазины в MVP **не хранятся**: заказ делается по ссылкам.
