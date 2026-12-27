import { useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { catalogApi } from '../api/endpoints';
import type { RecipeSearchParams } from '../api/types';
import { RecipeCard } from '../components/RecipeCard';
import { Async, ChipToggle, Pager } from '../components/ui';
import { useAsync } from '../lib/useAsync';

const PAGE_SIZE = 24;

/** Filters live in the URL, so a search can be shared and the back button restores it. */
function readParams(params: URLSearchParams): RecipeSearchParams {
  const maxCookTime = Number(params.get('maxCookTime'));
  return {
    q: params.get('q') ?? undefined,
    cuisine: params.get('cuisine') ?? undefined,
    category: params.get('category') ?? undefined,
    tag: params.getAll('tag'),
    maxCookTime: maxCookTime > 0 ? maxCookTime : undefined,
    page: Number(params.get('page') ?? 0),
    size: PAGE_SIZE,
  };
}

export function CatalogPage() {
  const { t, i18n } = useTranslation();
  const published = useAsync(async () => {
    const response = await fetch('/published/' + i18n.language + '.json');
    return response.ok && (await response.json()) === true;
  }, []);
  const [params, setParams] = useSearchParams();
  const search = readParams(params);
  const references = useAsync(() => catalogApi.references(), []);
  const recipes = useAsync(() => catalogApi.search(search), [params.toString()]);
  const [query, setQuery] = useState(search.q ?? '');

  function update(changes: Partial<RecipeSearchParams>) {
    const next = { ...search, page: 0, ...changes };
    const p = new URLSearchParams();
    if (next.q) p.set('q', next.q);
    if (next.cuisine) p.set('cuisine', next.cuisine);
    if (next.category) p.set('category', next.category);
    next.tag?.forEach((tag) => p.append('tag', tag));
    if (next.maxCookTime) p.set('maxCookTime', String(next.maxCookTime));
    if (next.page) p.set('page', String(next.page));
    setParams(p);
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    update({ q: query.trim() || undefined });
  }

  return (
    <div className="stack">
      <h1>{t('catalog.title')}</h1>
      {published.data && <a href={'/' + i18n.language + '/recipes'}>
        {i18n.language === 'ru' ? 'Подборки по категориям и кухням' : 'Browse by category and cuisine'}
      </a>}
      <form className="card stack" onSubmit={submit}>
        <div className="row">
          <input type="search" className="grow" placeholder={t('catalog.query')} value={query}
                 onChange={(e) => setQuery(e.target.value)} />
          <button type="submit" className="primary">{t('common.search')}</button>
        </div>
        <Async state={references}>
          {(refs) => (
            <>
              <div className="grid">
                <label>
                  {t('catalog.cuisine')}
                  <select value={search.cuisine ?? ''} onChange={(e) => update({ cuisine: e.target.value || undefined })}>
                    <option value="">{t('common.any')}</option>
                    {refs.cuisines.map((c) => <option key={c.code} value={c.code}>{c.name}</option>)}
                  </select>
                </label>
                <label>
                  {t('catalog.category')}
                  <select value={search.category ?? ''}
                          onChange={(e) => update({ category: e.target.value || undefined })}>
                    <option value="">{t('common.any')}</option>
                    {refs.mealCategories.map((c) => <option key={c.code} value={c.code}>{c.name}</option>)}
                  </select>
                </label>
                <label>
                  {t('catalog.maxCookTime')}
                  <input type="number" min={1} value={search.maxCookTime ?? ''}
                         onChange={(e) => update({ maxCookTime: Number(e.target.value) || undefined })} />
                </label>
              </div>
              <ChipToggle options={refs.tags.map((tag) => tag.code)} selected={search.tag ?? []}
                          label={(code) => refs.tags.find((tag) => tag.code === code)?.name ?? code}
                          onChange={(tag) => update({ tag })} />
            </>
          )}
        </Async>
      </form>
      <Async state={recipes}>
        {(page) => (
          <>
            <p className="muted">{t('catalog.found', { count: page.totalElements })}</p>
            {page.content.length === 0 && <p>{t('catalog.empty')}</p>}
            <div className="cards">
              {page.content.map((r) => <RecipeCard key={r.id} recipe={r} />)}
            </div>
            <Pager page={page.page} totalPages={page.totalPages} onPage={(p) => update({ page: p })} />
          </>
        )}
      </Async>
    </div>
  );
}
