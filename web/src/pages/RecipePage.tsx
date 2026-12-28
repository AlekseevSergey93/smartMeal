import { useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { catalogApi } from '../api/endpoints';
import { IngredientList } from '../components/IngredientList';
import { Async, MacroLine } from '../components/ui';
import { PhotoCredit } from '../components/PhotoCredit';
import { currentLanguage } from '../i18n';
import { useAsync } from '../lib/useAsync';
import { appRecipe, event } from '../publication/measurement';

export function RecipePage() {
  const { t } = useTranslation();
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const language = currentLanguage();
  const [unpublished, setUnpublished] = useState('');
  useEffect(() => {
    if (!/^[a-f0-9-]{36}$/.test(id)) return;
    const controller = new AbortController();
    void fetch('/published/' + language + '/' + id + '.json', { signal: controller.signal })
      .then(response => response.ok ? response.json() : null)
      .catch(() => null)
      .then(path => {
        if (controller.signal.aborted) return;
        if (typeof path === 'string'
            && path.startsWith('/' + language + '/recipes/') && path.endsWith('-' + id)) {
          window.location.replace(path);
        } else setUnpublished(language + id);
      });
    return () => controller.abort();
  }, [id, language]);
  const recipe = useAsync(() => catalogApi.get(id), [id]);
  useEffect(() => {
    if (unpublished === language + id && recipe.data?.id === id && !recipe.error) appRecipe(id);
  }, [unpublished, language, id, recipe.data, recipe.error]);
  const [servings, setServings] = useState(1);
  // FR-15: ingredients for one serving by default; recalculated by the server for N servings.
  const ingredients = useAsync(async () => ({
    items: await catalogApi.ingredients(id, servings), id, servings,
  }), [id, servings]);
  const shown = useRef({ id, servings });
  useEffect(() => {
    const result = ingredients.data;
    if (!result) return;
    if (shown.current.id === result.id && shown.current.servings !== result.servings) event('change_servings');
    shown.current = { id: result.id, servings: result.servings };
  }, [ingredients.data]);

  return (
    <div className="stack">
      <button type="button" className="link back" onClick={() => navigate(-1)}>← {t('common.back')}</button>
      <Async state={recipe}>
        {(r) => (
          <article className="stack">
            <div className="recipe-head">
              {r.imageUrl && (
                <div>
                  <img src={r.imageUrl} alt="" className="hero" />
                  <PhotoCredit recipe={r} detailed />
                </div>
              )}
              <div className="stack">
                <h1>{r.title}</h1>
                {r.locale !== currentLanguage() && <p className="warning small">{t('recipe.originalLanguage')}</p>}
                <div className="muted">
                  {[r.cuisine?.name, r.category?.name,
                    r.cookTimeMin ? `${r.cookTimeMin} ${t('common.min')}` : null,
                    r.difficulty ? t(`enums.difficulty.${r.difficulty}`) : null]
                    .filter(Boolean).join(' · ')}
                </div>
                {r.tags.length > 0 && (
                  <div className="chips">{r.tags.map((tag) => <span key={tag.code} className="chip">{tag.name}</span>)}</div>
                )}
                <div>
                  <h3>{t('recipe.nutritionPerServing')}</h3>
                  <MacroLine value={r.nutrition} />
                </div>
                {r.allergens.length > 0 && (
                  <p className="small">
                    <b>{t('recipe.allergens')}:</b> {r.allergens.map((a) => t(`enums.allergen.${a}`)).join(', ')}
                  </p>
                )}
                {r.equipment.length > 0 && (
                  <p className="small"><b>{t('recipe.equipment')}:</b> {r.equipment.map((e) => e.name).join(', ')}</p>
                )}
                {r.description && <p>{r.description}</p>}
              </div>
            </div>

            <section className="card">
              <div className="row spread">
                <h2>{t('recipe.ingredients')}</h2>
                <label className="inline">
                  {t('common.servings')}
                  <input type="number" min={1} max={100} value={servings} className="short"
                         onChange={(e) => setServings(Math.min(100, Math.max(1, Number(e.target.value) || 1)))} />
                </label>
              </div>
              <Async state={ingredients}>
                {(list) => <IngredientList items={list.items} />}
              </Async>
            </section>

            <section className="card">
              <h2>{t('recipe.steps')}</h2>
              <ol className="steps">
                {r.steps.map((step) => (
                  <li key={step.number}>
                    <p>{step.text}</p>
                    {step.durationMin && <small className="muted">{step.durationMin} {t('common.min')}</small>}
                    {step.imageUrl && <img src={step.imageUrl} alt="" loading="lazy" />}
                  </li>
                ))}
              </ol>
            </section>
          </article>
        )}
      </Async>
    </div>
  );
}
