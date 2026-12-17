import { Link } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { shoppingApi } from '../api/endpoints';
import { Async } from '../components/ui';
import { formatDate } from '../lib/format';
import { useAsync } from '../lib/useAsync';

export function ShoppingPage() {
  const { t } = useTranslation();
  const lists = useAsync(() => shoppingApi.list(), []);
  return (
    <div className="stack">
      <h1>{t('shopping.title')}</h1>
      <section className="card">
        <Async state={lists}>
          {(items) => items.length === 0 ? <p className="muted">{t('shopping.empty')}</p> : (
            <ul className="list">
              {items.map((l) => (
                <li key={l.id} className="row spread">
                  <span>{t('shopping.period', { date: formatDate(l.startDate), count: l.days })}</span>
                  <Link to={`/shopping/${l.id}`}>{t('plans.open')}</Link>
                </li>
              ))}
            </ul>
          )}
        </Async>
      </section>
    </div>
  );
}
