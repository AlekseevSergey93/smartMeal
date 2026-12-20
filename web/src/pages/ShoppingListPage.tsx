import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { shoppingApi } from '../api/endpoints';
import type { CartOptionsResponse, ShoppingItemResponse } from '../api/types';
import { Async, ErrorBox, Loading } from '../components/ui';
import { formatDate, formatEur, formatNumber } from '../lib/format';
import { useAsync } from '../lib/useAsync';

export function ShoppingListPage() {
  const { t } = useTranslation();
  const { id = '' } = useParams();
  const list = useAsync(() => shoppingApi.get(id), [id]);
  const [error, setError] = useState<unknown>();
  const [pending, setPending] = useState<string | null>(null);
  // Cart options depend on the included items: they are recalculated on demand, never kept stale.
  const [cart, setCart] = useState<CartOptionsResponse | null>(null);
  const [cartError, setCartError] = useState<unknown>();
  const [cartLoading, setCartLoading] = useState(false);

  async function toggle(item: ShoppingItemResponse) {
    setPending(item.id);
    setError(undefined);
    try {
      list.setData(await shoppingApi.setInclude(id, item.id, !item.include));
      setCart(null);
    } catch (e) {
      setError(e);
    } finally {
      setPending(null);
    }
  }

  async function findCart() {
    setCartLoading(true);
    setCartError(undefined);
    try {
      setCart(await shoppingApi.cartOptions(id));
    } catch (e) {
      setCartError(e);
    } finally {
      setCartLoading(false);
    }
  }

  return (
    <div className="stack">
      <Link to="/shopping" className="back">← {t('shopping.title')}</Link>
      <Async state={list}>
        {(l) => (
          <>
            <h1>{t('shopping.list')}: {t('shopping.period', { date: formatDate(l.startDate), count: l.days })}</h1>
            <ErrorBox error={error} />
            <section className="card">
              <h2>{t('shopping.items')}</h2>
              <ItemTable items={l.items} busy={cartLoading || pending !== null} onToggle={toggle} />
            </section>
            {l.staples.length > 0 && (
              <section className="card">
                <h2>{t('shopping.staples')}</h2>
                <p className="muted small">{t('shopping.staplesHint')}</p>
                <ItemTable items={l.staples} busy={cartLoading || pending !== null} onToggle={toggle} />
              </section>
            )}
            <section className="card stack">
              <h2>{t('shopping.cartOptions')}</h2>
              <div>
                <button type="button" className="primary" disabled={cartLoading || pending !== null} onClick={findCart}>
                  {t('shopping.findCart')}
                </button>
              </div>
              {cartLoading && <Loading />}
              <ErrorBox error={cartError} />
              {cart && <CartOptions cart={cart} />}
            </section>
          </>
        )}
      </Async>
    </div>
  );
}

function ItemTable({ items, busy, onToggle }: {
  items: ShoppingItemResponse[];
  busy: boolean;
  onToggle(item: ShoppingItemResponse): void;
}) {
  const { t } = useTranslation();
  return (
    <ul className="items">
      {items.map((item) => (
        <li key={item.id} className={item.include ? '' : 'excluded'}>
          <label className="inline grow">
            <input type="checkbox" checked={item.include} disabled={busy}
                   aria-label={t('shopping.include')} onChange={() => onToggle(item)} />
            <span>{item.name}</span>
          </label>
          <span className="muted">
            {item.quantity !== null && item.unit
              ? `${formatNumber(item.quantity, 2)} ${t(`enums.unit.${item.unit}`)}`
              : '—'}
            {item.amountIncomplete && <span title={t('shopping.amountIncomplete')}> *</span>}
          </span>
        </li>
      ))}
    </ul>
  );
}

function CartOptions({ cart }: { cart: CartOptionsResponse }) {
  const { t } = useTranslation();
  const included = cart.options[0]?.stores.reduce((n, store) => n + store.lines.length, 0) ?? 0;
  return (
    <div className="stack">
      {cart.searchLimited && <p className="warning">{t('shopping.searchLimited')}</p>}
      {included > 0 && cart.missing.length > 0 && (
        <p className="warning">{t('shopping.partial', {
          included, total: included + cart.missing.length, maxStores: cart.maxStores,
        })}</p>
      )}
      {cart.options.length === 0 && <p className="muted">{t('shopping.noOptions')}</p>}
      {cart.options.map((option, index) => (
        <details key={index} className="cart-option" open={index === 0}>
          <summary>
            <b>{t('shopping.option', { n: index + 1 })}: {formatEur(option.total)}</b>
            <span className="muted"> · {option.stores.map((s) => s.storeName).join(' + ')}</span>
            {option.savings !== null && option.savings > 0 && (
              <span className="ok"> · {t('shopping.savings', { amount: formatEur(option.savings) })}</span>
            )}
            {option.stores.some((s) => s.feesExcluded) && (
              <span className="muted"> · {t('shopping.feesExcluded')}</span>
            )}
          </summary>
          <p className="small muted">
            {t('shopping.goods')} {formatEur(option.goods)} · {t('shopping.storeCosts')} {formatEur(option.storeCosts)}
          </p>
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
                  <li key={`${line.shoppingItemId}-${line.productId}`}>
                    <span className="grow">
                      {line.itemName}
                      <small className="muted"> — {line.productName}</small>
                    </span>
                    <span className="muted small">
                      {t('shopping.packs', {
                        count: line.packs,
                        pack: line.packGrams !== null
                          ? t('macros.grams', { value: formatNumber(line.packGrams) })
                          : formatEur(line.packPrice),
                      })}
                    </span>
                    <span>{formatEur(line.cost)}</span>
                    {line.url && <a href={line.url} target="_blank" rel="noreferrer">{t('shopping.link')}</a>}
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </details>
      ))}
      {cart.missing.length > 0 && (
        <div>
          <h4>{t('shopping.missing')}</h4>
          <p className="muted small">{cart.missing.map((m) => m.name).join(', ')}</p>
        </div>
      )}
    </div>
  );
}
