import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { catalogApi } from '../api/endpoints';
import type { RecipeIngredientView } from '../api/types';
import { Async, MacroLine } from '../components/ui';
import { currentLanguage } from '../i18n';
import { formatNumber, unitLabel } from '../lib/format';
import { useAsync } from '../lib/useAsync';

export function RecipePage() {
  const { t } = useTranslation();
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const recipe = useAsync(() => catalogApi.get(id), [id]);
  const [servings, setServings] = useState(1);
  // FR-15: ingredients for one serving by default; recalculated by the server for N servings.
  const ingredients = useAsync(() => catalogApi.ingredients(id, servings), [id, servings]);

  return (
    <div className="stack">
      <button type="button" className="link back" onClick={() => navigate(-1)}>← {t('common.back')}</button>
      <Async state={recipe}>
        {(r) => (
          <article className="stack">
            <div className="recipe-head">
              {r.imageUrl && <img src={r.imageUrl} alt="" className="hero" />}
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
                {(list) => <IngredientList items={list} />}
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

            {r.sourceUrl && (
              <p className="small muted">
                {t('recipe.source')}: <a href={r.sourceUrl} target="_blank" rel="noreferrer">{r.source}</a>
              </p>
            )}
          </article>
        )}
      </Async>
    </div>
  );
}

function IngredientList({ items }: { items: RecipeIngredientView[] }) {
  const { t } = useTranslation();
  return (
    <ul className="ingredients">
      {items.map((i, index) => (
        <li key={`${i.ingredientCode ?? i.originalText}-${index}`}>
          <span>{i.name}</span>
          <span className="muted">
            {i.toTaste
              ? t('recipe.toTaste')
              : [i.quantity !== null ? formatNumber(i.quantity, 2) : null, i.unit ? unitLabel(t, i.unit) : null,
                 i.grams !== null && i.unit !== 'G' ? `(${t('macros.grams', { value: formatNumber(i.grams) })})` : null]
                .filter(Boolean).join(' ')}
            {i.staple && <span className="chip small">{t('recipe.staple')}</span>}
          </span>
        </li>
      ))}
    </ul>
  );
}
