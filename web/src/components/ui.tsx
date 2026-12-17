import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import type { Macros } from '../api/types';
import { errorMessage } from '../lib/errors';
import { formatNumber } from '../lib/format';

export function ErrorBox({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const { t } = useTranslation();
  if (!error) return null;
  const { message, detail } = errorMessage(t, error);
  return (
    <div className="error" role="alert">
      <span>{message}</span>
      {detail && <small className="muted"> {detail}</small>}
      {onRetry && (
        <button type="button" className="link" onClick={onRetry}>
          {t('common.retry')}
        </button>
      )}
    </div>
  );
}

export function Loading() {
  const { t } = useTranslation();
  return <p className="muted">{t('common.loading')}</p>;
}

/** Loading → error → content, the common shape of every page section. */
export function Async<T>({ state, children }: {
  state: { data: T | undefined; error: unknown; loading: boolean; reload(): void };
  children: (data: T) => ReactNode;
}) {
  if (state.error) return <ErrorBox error={state.error} onRetry={state.reload} />;
  if (state.data === undefined) return <Loading />;
  return <>{children(state.data)}</>;
}

export function MacroLine({ value, compact }: { value: Macros | null | undefined; compact?: boolean }) {
  const { t } = useTranslation();
  if (!value) return <span className="muted">—</span>;
  const g = (n: number) => t('macros.grams', { value: formatNumber(n) });
  return (
    <span className="macros">
      <b>{formatNumber(value.kcal)} {t('common.kcal')}</b>
      {compact ? (
        <span className="muted"> · {g(value.protein)} / {g(value.fat)} / {g(value.carbs)}</span>
      ) : (
        <span className="muted">
          {' · '}{t('macros.protein')} {g(value.protein)} · {t('macros.fat')} {g(value.fat)}
          {' · '}{t('macros.carbs')} {g(value.carbs)}
        </span>
      )}
    </span>
  );
}

export function ChipToggle<T extends string>({ options, selected, label, onChange }: {
  options: readonly T[];
  selected: readonly T[];
  label: (option: T) => string;
  onChange(next: T[]): void;
}) {
  const toggle = (option: T) =>
    onChange(selected.includes(option) ? selected.filter((s) => s !== option) : [...selected, option]);
  return (
    <div className="chips">
      {options.map((option) => (
        <button
          key={option}
          type="button"
          className={selected.includes(option) ? 'chip on' : 'chip'}
          aria-pressed={selected.includes(option)}
          onClick={() => toggle(option)}
        >
          {label(option)}
        </button>
      ))}
    </div>
  );
}

export function Pager({ page, totalPages, onPage }: { page: number; totalPages: number; onPage(page: number): void }) {
  const { t } = useTranslation();
  if (totalPages <= 1) return null;
  return (
    <div className="pager">
      <button type="button" disabled={page <= 0} onClick={() => onPage(page - 1)}>{t('common.prev')}</button>
      <span className="muted">{t('common.page', { page: page + 1, total: totalPages })}</span>
      <button type="button" disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>
        {t('common.next')}
      </button>
    </div>
  );
}
