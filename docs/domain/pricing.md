# Pricing

## Сущности

**`store`**: id, code, name, type (`ONLINE`, `OFFLINE`), base_url, delivery_fee, free_delivery_from, min_order, enabled.

**`store_product`**

| Поле | Описание |
|---|---|
| id | UUID |
| store_id, external_id | уникальная пара; `external_id` — ID/SKU товара на сайте |
| name_original | название как в магазине (часто греческое) |
| name_en | перевод на английский |
| url | ссылка на карточку товара |
| pack_qty, pack_unit | фасовка (500, `G`) |
| regular_price | обычная цена, EUR |
| promo_price, promo_label, promo_until | скидка: цена, тип («1+1», «-30%»), срок |
| ingredient_id | сопоставленный ингредиент, nullable |
| match_confidence, match_status | `AUTO`, `CONFIRMED`, `REJECTED`, `PENDING` |
| is_deleted | товар пропал из выгрузки |
| first_seen_at, last_seen_at | |

Переводы на RU: `store_product_i18n`. Название для показа берётся из сопоставленного ингредиента или переводится.

**`price_history`**: store_product_id, regular_price, promo_price, captured_at.
**`scrape_run`**: id, store_id, started_at, finished_at, status (`RUNNING`, `SUCCESS`, `FAILED`, `ABORTED`), items_found, added, removed, price_changed, error.
**`store_product_snapshot`**: run_id, store_id, external_id, name, url, pack, regular_price, promo_price, promo_label, promo_until.

## Эффективная цена
`effective_price = promo_price`, если `promo_price` задана и `promo_until ≥ today`, иначе `regular_price`.

## Источники
- Онлайн-каталоги супермаркетов Лимасола (Alphamega, Sklavenitis, Papantoniou, Metro и др.). Список уточняется в фазе 5.
- Офлайн-магазины (например, Lidl) напрямую не сканируются. Варианты: государственный сервис цен e-kalathi (формат и условия нужно проверить), агрегаторы доставки (Wolt / Bolt Market), ручной ввод.
- Скраперы: интерфейс `StoreScraper` → `List<ScrapedProduct>`; Jsoup или Playwright.

## Расписание (конфиг)
```yaml
smartmeal:
  pricing:
    sync:
      cron: "0 0 4 * * *"          # по умолчанию раз в сутки
      max-disappear-ratio: 0.2
    stores:
      alphamega:
        enabled: true
        cron: "0 0 4 * * *"        # опционально — своё расписание
```
Запуск через `@Scheduled` + ShedLock.

## Алгоритм синхронизации магазина

```mermaid
flowchart TD
    A[cron] --> B[scrape_run RUNNING]
    B --> C[скрапер → store_product_snapshot]
    C --> D{выгрузка пустая или пропало<br/>> max-disappear-ratio?}
    D -- да --> X[scrape_run ABORTED, алерт,<br/>изменений нет]
    D -- нет --> E[1. Новые: INSERT, которых нет;<br/>вернувшиеся: is_deleted=false]
    E --> F[2. Пропавшие: is_deleted=true]
    F --> G[3. Цены: для is_deleted=false,<br/>где regular/promo изменились →<br/>UPDATE + INSERT price_history]
    G --> H[scrape_run SUCCESS]
    H --> I[новые товары → перевод EL→EN<br/>и сопоставление с Ingredient]
    H --> J[событие PricesUpdated]
```

- Шаги 1–3 — set-based SQL в одной транзакции на магазин.
- Товар идентифицируется по `(store_id, external_id)`, не по названию.
- `last_seen_at` обновляется у всех товаров, найденных в снимке.
- Снимки старше N дней удаляются (конфиг).

## Перевод названий
Греческое название → EN (LLM-батч). Результат кэшируется по хэшу `name_original`, повторно не переводится.

## Сопоставление товар ↔ ингредиент
1. Парсинг фасовки из названия (`500g`, `1kg`, `1L`, `6x`).
2. Правила и словарь синонимов (`ingredient_alias`).
3. LLM-классификатор → `ingredient_code` + `confidence`.
4. `confidence ≥ порог` → `AUTO`, иначе `PENDING` (ручная модерация на админ-странице).
5. `CONFIRMED` и `REJECTED` не пересчитываются автоматически.
