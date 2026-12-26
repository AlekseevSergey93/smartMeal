import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { adminApi } from '../api/endpoints';
import { MATCH_STATUSES, type MatchStatus, type ProductMatchView } from '../api/types';
import { Async, ErrorBox, Pager } from '../components/ui';
import { formatEur, formatNumber } from '../lib/format';
import { useAsync } from '../lib/useAsync';
import { useIngredientSearch } from '../lib/useIngredientSearch';

/** Moderation of product ↔ ingredient matches (REST from phase 5, /api/v1/admin/pricing/matches). */
export function AdminMatchesPage() {
  const { t } = useTranslation();
  const [status, setStatus] = useState<MatchStatus>('PENDING');
  const [page, setPage] = useState(0);
  const matches = useAsync(() => adminApi.matches(status, page), [status, page]);

  return (
    <div className="stack">
      <h1>{t('admin.title')}</h1>
      <label className="inline">
        {t('admin.status')}
        <select value={status} onChange={(e) => { setStatus(e.target.value as MatchStatus); setPage(0); }}>
          {MATCH_STATUSES.map((s) => <option key={s} value={s}>{t(`admin.statuses.${s}`)}</option>)}
        </select>
      </label>
      <Async state={matches}>
        {(result) => (
          <>
            {result.content.length === 0 && <p className="muted">{t('admin.empty')}</p>}
            <div className="stack">
              {result.content.map((m) => <MatchRow key={m.id} match={m} onDecided={matches.reload} />)}
            </div>
            <Pager page={result.page} totalPages={result.totalPages} onPage={setPage} />
          </>
        )}
      </Async>
    </div>
  );
}

function MatchRow({ match, onDecided }: { match: ProductMatchView; onDecided(): void }) {
  const { t } = useTranslation();
  const [code, setCode] = useState('');
  const [searching, setSearching] = useState(false);
  const found = useIngredientSearch(searching ? code : '');
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);

  async function decide(decision: 'CONFIRMED' | 'REJECTED') {
    setBusy(true);
    setError(undefined);
    try {
      await adminApi.decide(match.id, decision, decision === 'CONFIRMED' ? code.trim() || undefined : undefined);
      onDecided();
    } catch (e) {
      setError(e);
      setBusy(false);
    }
  }

  return (
    <section className="card stack">
      <div className="row spread">
        <div>
          <b>{match.nameEn ?? match.nameOriginal}</b>
          {match.nameEn && match.nameEn !== match.nameOriginal && <small className="muted"> ({match.nameOriginal})</small>}
          <div className="small muted">
            {[match.storeCode, match.brand, match.category,
              match.packQty !== null ? `${formatNumber(match.packQty, 2)} ${match.packUnit ?? ''}` : null]
              .filter(Boolean).join(' · ')}
          </div>
        </div>
        <div className="small">
          {t('admin.price')}: <b>{formatEur(match.effectivePrice)}</b>
          {match.url && <> · <a href={match.url} target="_blank" rel="noreferrer">{t('shopping.link')}</a></>}
        </div>
      </div>
      <div className="small">
        {t('admin.suggestion')}: <b>{match.ingredientName ?? match.ingredientCode ?? '—'}</b>
        {match.recipeCount != null && <> · {t('admin.recipeCount')} {formatNumber(match.recipeCount)}</>}
        {match.confidence !== null && <> · {t('admin.confidence')} {formatNumber(match.confidence * 100)}%</>}
        {' · '}{t(`admin.statuses.${match.status}`)}
      </div>
      <div className="row">
        <input type="search" aria-label={t('admin.otherIngredient')} placeholder={t('admin.otherIngredient')}
               value={code} disabled={busy} onChange={(e) => { setSearching(true); setCode(e.target.value); }} />
        <button type="button" className="primary" disabled={busy || (!code.trim() && !match.ingredientCode)}
                onClick={() => decide('CONFIRMED')}>{t('admin.confirm')}</button>
        <button type="button" disabled={busy} onClick={() => decide('REJECTED')}>{t('admin.reject')}</button>
      </div>
      {searching && found.length > 0 && (
        <ul className="suggestions">
          {found.map((i) => (
            <li key={i.code}>
              <button type="button" className="link" disabled={busy}
                      onClick={() => { setCode(i.code); setSearching(false); }}>
                {i.name} · {i.code}
              </button>
            </li>
          ))}
        </ul>
      )}
      <ErrorBox error={error} />
    </section>
  );
}
