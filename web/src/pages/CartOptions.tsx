import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { CartOptionResponse, CartOptionsResponse, MissingItemResponse } from '../api/types';
import { formatEur, formatNumber } from '../lib/format';
import { PurchaseLine } from './PurchaseLine';

function itemCount(option: CartOptionResponse) {
  return option.stores.reduce((count, store) => count + store.lines.length, 0);
}

interface ProductActions {
  busy: boolean;
  onChoose(itemId: string, productId: string | null): void;
}

export function CartOptions({ cart, busy, onChoose }: ProductActions & { cart: CartOptionsResponse }) {
  const { t } = useTranslation();
  const [choice, setChoice] = useState<CartOptionResponse>();
  const { options, comparison, maxStores, searchLimited } = cart;
  const best = options[0];
  const all = [...options, ...comparison];
  const selected = choice && all.includes(choice) ? choice : best;
  const total = (best ? itemCount(best) : 0) + cart.missing.length;
  const single = options.find(o => o.stores.length === 1);
  const feesExcluded = all.some(o => o.stores.some(s => s.feesExcluded));

  function choices(rows: CartOptionResponse[], sameItems: boolean) {
    return (
      <div className="cart-choices">
        {rows.map((row, i) => {
          const stores = row.stores.length;
          // The API omits duplicate winners. A limit of four may still favor three stores.
          const through = i === 0 ? maxStores : rows[i - 1].stores.length - 1;
          return (
            <button type="button" className="cart-option" key={stores}
                    aria-pressed={selected === row} onClick={() => setChoice(row)}>
              <span>
                <b>{t('shopping.storeCount', { count: stores })}</b>
                {!searchLimited && through > stores && <small className="muted">{t('shopping.limit', { max: through })}</small>}
              </span>
              <span>
                {t('shopping.coverage', { included: itemCount(row), total })}
                {i === 0 && !searchLimited && rows.length > 1 && (
                  <small className="ok">{t(sameItems ? 'shopping.bestPrice' : 'shopping.mostItems')}</small>
                )}
              </span>
              <span className="cart-price">
                <b>{formatEur(row.total)}</b>
                {sameItems && row.savings !== null && row.savings > 0 && (
                  <small className="ok">{t('shopping.savings', { amount: formatEur(row.savings) })}</small>
                )}
              </span>
              <small className="muted cart-stores">{row.stores.map(s => s.storeName).join(' + ')}</small>
            </button>
          );
        })}
      </div>
    );
  }

  return (
    <div className="stack">
      {cart.selections?.map(selection => (
        <div className="row spread small" key={selection.shoppingItemId}>
          <span>
            <b>{selection.itemName}</b> · {t(selection.available ? 'shopping.manualChoice' : 'shopping.noLongerAvailable')}
          </span>
          <button type="button" className="link" disabled={busy}
                  onClick={() => onChoose(selection.shoppingItemId, null)}>{t('shopping.autoChoice')}</button>
        </div>
      ))}
      {searchLimited && <p className="warning">{t('shopping.searchLimited')}</p>}
      {!best && <p className="muted">{t('shopping.noOptions')}</p>}
      {best && (
        <>
          <div className="small muted">
            <p>{t('shopping.pick')}</p>
            {feesExcluded && <p>{t('shopping.feesExcluded')}</p>}
            {comparison.length === 0 && single && options.length > 1 && (
              <p>{t('shopping.vsSingle', { store: single.stores[0].storeName })}</p>
            )}
          </div>
          {choices(options, comparison.length === 0)}
          {options.length === 1 && maxStores > 1 && !searchLimited && (
            <p className="muted small">{t('shopping.noSavings')}</p>
          )}
          {comparison.length > 0 && single && (
            <section className="cart-choices">
              <h3>{t('shopping.compare')}</h3>
              <p className="muted small">{t('shopping.compareHint', {
                store: single.stores[0].storeName, included: itemCount(single), total,
              })}</p>
              {choices(comparison, true)}
              {comparison.length === 1 && !searchLimited && <p className="muted small">{t('shopping.noSavings')}</p>}
            </section>
          )}
        </>
      )}
      {selected ? <Purchase option={selected} comparison={comparison.includes(selected)} busy={busy} onChoose={onChoose} />
        : <Missing items={cart.missing} />}
    </div>
  );
}

function Missing({ items }: { items: MissingItemResponse[] }) {
  const { t } = useTranslation();
  if (items.length === 0) return null;
  return (
    <div>
      <h4>{t('shopping.missing')} · {t('shopping.buySeparately')}</h4>
      <ul className="cart-missing small">
        {items.map(item => (
          <li key={item.shoppingItemId}>
            <b>{item.name}</b>
            {item.grams !== null && item.grams > 0 && ` · ${t('macros.grams', { value: formatNumber(item.grams, 2) })}`}
            <span className="muted"> — {t(`shopping.reasons.${item.reason}`)}
              {item.stores.length > 0 && ` · ${item.stores.join(', ')}`}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}

function Purchase({ option, comparison, busy, onChoose }: ProductActions & {
  option: CartOptionResponse; comparison: boolean;
}) {
  const { t } = useTranslation();
  return (
    <section className="stack">
      <div aria-live="polite">
        <h3>{t('shopping.purchase')} · {t('shopping.storeCount', { count: option.stores.length })} · {formatEur(option.total)}</h3>
        <p className="small muted">
          {t('shopping.goods')} {formatEur(option.goods)} · {t('shopping.storeCosts')} {formatEur(option.storeCosts)}
        </p>
      </div>
      {comparison && option.missing.length > 0 ? (
        <p className="small muted">{t('shopping.outsideComparison')} · {option.missing.map(item => item.name).join(', ')}</p>
      ) : <Missing items={option.missing} />}
      {option.stores.map((store) => (
        <div key={store.storeCode} className="store">
          <h4>
            {store.storeName}{' '}
            <small className="muted">
              ({t(store.online ? 'shopping.online' : 'shopping.offline')}) · {formatEur(store.goods)}
              {store.storeCost > 0 && ` + ${formatEur(store.storeCost)}`}
            </small>
          </h4>
          <ul className="items">
            {store.lines.map((line) => (
              <PurchaseLine key={line.shoppingItemId} line={line} busy={busy} onChoose={onChoose} />
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}
