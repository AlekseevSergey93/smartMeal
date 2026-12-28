import { useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { planApi, shoppingApi } from '../api/endpoints';
import type {
  AlternativeResponse, DayResponse, MealPlanResponse, PlannedMealResponse, SlotView, VariantResponse,
} from '../api/types';
import { RecipeCard } from '../components/RecipeCard';
import { Async, ErrorBox, Loading, MacroLine } from '../components/ui';
import { formatDate, formatEur, formatNumber } from '../lib/format';
import { useAsync } from '../lib/useAsync';
import { usePolling } from '../lib/usePolling';
import { event } from '../publication/measurement';

/** A meal position being replaced (or filled, in a manual day). */
interface Target {
  dayNo: number;
  variantNo: number;
  slot: SlotView;
}

export function PlanPage() {
  const { t } = useTranslation();
  const { id = '' } = useParams();
  const plan = useAsync(() => planApi.get(id), [id]);
  const [dayNo, setDayNo] = useState(1);
  const [target, setTarget] = useState<Target | null>(null);
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);
  const pendingList = useRef<string | null>(null);

  async function confirm(planId: string) {
    const confirmed = await planApi.confirm(planId);
    if (confirmed.status === 'CONFIRMED' && event('confirm_meal_plan')) pendingList.current = planId;
    return confirmed;
  }

  function listReady(planId: string) {
    if (pendingList.current !== planId) return;
    pendingList.current = null;
    event('shopping_list_ready');
  }

  /** Every change returns the plan or the variant; the plan is reloaded when its totals (budget) change. */
  async function mutate(action: () => Promise<unknown>) {
    setBusy(true);
    setError(undefined);
    try {
      const result = await action();
      if (result && typeof result === 'object' && 'dayPlans' in result) plan.setData(result as MealPlanResponse);
      else plan.setData(await planApi.get(id));
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="stack">
      <Link to="/plans" className="back">← {t('plans.title')}</Link>
      <Async state={plan}>
        {(p) => {
          const draft = p.status === 'DRAFT';
          const day = p.dayPlans.find((d) => d.dayNo === dayNo) ?? p.dayPlans[0];
          return (
            <>
              <PlanHeader plan={p} busy={busy} onConfirm={() => mutate(() => confirm(p.id))} onReady={listReady} />
              <ErrorBox error={error} />
              <div className="tabs" role="tablist">
                {p.dayPlans.map((d) => (
                  <button key={d.dayNo} type="button" role="tab" aria-selected={d.dayNo === day.dayNo}
                          className={d.dayNo === day.dayNo ? 'tab on' : 'tab'} onClick={() => setDayNo(d.dayNo)}>
                    {t('plans.day', { n: d.dayNo })}
                    <small className="muted"> {formatDate(d.date)}</small>
                  </button>
                ))}
              </div>
              {day && (
                <DayView
                  plan={p}
                  day={day}
                  draft={draft}
                  busy={busy}
                  onSelect={(v) => mutate(() => planApi.selectVariant(p.id, day.dayNo, v))}
                  onManual={() => mutate(() => planApi.addManualVariant(p.id, day.dayNo))}
                  onReplace={(variantNo, slot) => setTarget({ dayNo: day.dayNo, variantNo, slot })}
                  onClear={(variantNo, mealNo) => mutate(() => planApi.removeMeal(p.id, day.dayNo, variantNo, mealNo))}
                />
              )}
              {target && (
                <AlternativesDialog
                  planId={p.id}
                  target={target}
                  onClose={() => setTarget(null)}
                  onChoose={(alt) => {
                    setTarget(null);
                    void mutate(() => planApi.setMeal(p.id, target.dayNo, target.variantNo, target.slot.mealNo,
                      alt.recipe.id, alt.portionMultiplier));
                  }}
                />
              )}
            </>
          );
        }}
      </Async>
    </div>
  );
}

function PlanHeader({ plan, busy, onConfirm, onReady }: {
  plan: MealPlanResponse; busy: boolean; onConfirm(): void; onReady(planId: string): void;
}) {
  const { t } = useTranslation();
  const incompleteDays = plan.dayPlans
    .filter((day) => !day.variants.some((v) => v.selected && v.meals.length === plan.mealsPerDay))
    .map((day) => day.dayNo);
  return (
    <section className="card stack">
      <div className="row spread">
        <h1>{formatDate(plan.startDate)} · {t('plans.daysCount', { count: plan.days })}</h1>
        <span className={plan.status === 'CONFIRMED' ? 'ok' : 'muted'}>{t(`enums.planStatus.${plan.status}`)}</span>
      </div>
      <p><span className="muted">{t('plans.target')}: </span><MacroLine value={plan.target} /></p>
      <p className="small">
        {t('plans.selectedCost')}: <b>{formatEur(plan.selectedCostEur)}</b>
        {plan.budgetEur !== null && (
          <> · {t('plans.budget')}: {formatEur(plan.budgetEur)} · {t('plans.remainingBudget')}:{' '}
            <b className={plan.remainingBudgetEur !== null && plan.remainingBudgetEur < 0 ? 'error-text' : ''}>
              {formatEur(plan.remainingBudgetEur)}
            </b></>
        )}
      </p>
      {plan.status === 'DRAFT' ? (
        <div className="row">
          <button type="button" className="primary" disabled={busy || incompleteDays.length > 0} onClick={onConfirm}>{t('plans.confirm')}</button>
          {incompleteDays.length > 0 ? (
            <small className="warning">{t('plans.incompleteDays', { days: incompleteDays.join(', ') })}</small>
          ) : (
            <small className="muted">{t('plans.confirmHint')}</small>
          )}
        </div>
      ) : (
        <ShoppingLink planId={plan.id} onReady={onReady} />
      )}
    </section>
  );
}

/**
 * The list is built asynchronously after confirmation (ADR-9): right after it there is none yet,
 * so the page polls until it appears (usually within a second) and then links to it.
 */
function ShoppingLink({ planId, onReady }: { planId: string; onReady(planId: string): void }) {
  const { t } = useTranslation();
  const lists = usePolling(() => shoppingApi.list(planId), (result) => result.length > 0, [planId]);
  const list = lists.data?.[0];
  useEffect(() => {
    if (list?.mealPlanId === planId) onReady(planId);
  }, [list, planId, onReady]);
  return (
    <div className="row">
      <span className="ok">{t('plans.confirmed')}</span>
      {list && <Link to={`/shopping/${list.id}`}>{t('plans.toShopping')} →</Link>}
      {lists.polling && !list && <span className="muted">{t('shopping.building')}</span>}
      {(lists.gaveUp || lists.error !== undefined) && (
        <>
          <span className="warning">{t('shopping.buildingSlow')}</span>
          <button type="button" className="link" onClick={lists.restart}>{t('common.retry')}</button>
        </>
      )}
    </div>
  );
}

function DayView({ plan, day, draft, busy, onSelect, onManual, onReplace, onClear }: {
  plan: MealPlanResponse;
  day: DayResponse;
  draft: boolean;
  busy: boolean;
  onSelect(variantNo: number): void;
  onManual(): void;
  onReplace(variantNo: number, slot: SlotView): void;
  onClear(variantNo: number, mealNo: number): void;
}) {
  const { t } = useTranslation();
  // A confirmed plan shows only the chosen option of each day.
  const variants = draft ? day.variants : day.variants.filter((v) => v.selected);
  return (
    <div className="stack">
      <div className="variants">
        {variants.map((v) => (
          <VariantColumn key={v.variantNo} plan={plan} variant={v} draft={draft} busy={busy}
                         onSelect={() => onSelect(v.variantNo)}
                         onReplace={(slot) => onReplace(v.variantNo, slot)}
                         onClear={(mealNo) => onClear(v.variantNo, mealNo)} />
        ))}
      </div>
      {draft && (
        <div>
          <button type="button" disabled={busy} onClick={onManual}>{t('plans.buildManually')}</button>
        </div>
      )}
    </div>
  );
}

function VariantColumn({ plan, variant, draft, busy, onSelect, onReplace, onClear }: {
  plan: MealPlanResponse;
  variant: VariantResponse;
  draft: boolean;
  busy: boolean;
  onSelect(): void;
  onReplace(slot: SlotView): void;
  onClear(mealNo: number): void;
}) {
  const { t } = useTranslation();
  // Positions come from the plan's slots: a missing meal is an empty position of a manual day.
  const meals = new Map<number, PlannedMealResponse>(variant.meals.map((m) => [m.mealNo, m]));
  return (
    <section className={variant.selected ? 'card variant selected' : 'card variant'}>
      <div className="row spread">
        <h3>{variant.manual ? t('plans.manualVariant') : t('plans.variant', { n: variant.variantNo })}</h3>
        {variant.selected ? <span className="ok">{t('plans.selected')}</span> : draft && (
          <button type="button" disabled={busy} onClick={onSelect}>{t('plans.select')}</button>
        )}
      </div>
      <div className="small">
        <div><span className="muted">{t('plans.total')}: </span><MacroLine value={variant.totals} compact /></div>
        {variant.manual && (
          <div><span className="muted">{t('plans.remaining')}: </span><MacroLine value={variant.remaining} compact /></div>
        )}
        <div>
          <span className="muted">{t('plans.cost')}: </span>
          {variant.estCostEur !== null ? formatEur(variant.estCostEur) : <i className="muted">{t('plans.costUnknown')}</i>}
          {!variant.withinTolerance && variant.meals.length > 0 && (
            <span className="warning"> · {t('plans.outOfTolerance')}</span>
          )}
        </div>
      </div>
      {plan.slots.map((slot) => {
        const meal = meals.get(slot.mealNo);
        return (
          <div key={slot.mealNo} className="slot">
            <div className="slot-name">{t(`enums.slot.${slot.slot}`)}</div>
            {meal ? (
              <RecipeCard
                recipe={meal.recipe}
                footer={draft && (
                  <>
                    <button type="button" disabled={busy} onClick={() => onReplace(slot)}>{t('plans.replace')}</button>
                    {variant.manual && (
                      <button type="button" className="link" disabled={busy} onClick={() => onClear(slot.mealNo)}>
                        {t('plans.clear')}
                      </button>
                    )}
                  </>
                )}
              >
                <div className="small">
                  <MacroLine value={meal.nutrition} compact />
                  <div className="muted">
                    {t('plans.portion', { value: formatNumber(meal.portionMultiplier, 2) })}
                    {meal.costEur !== null && ` · ${formatEur(meal.costEur)}`}
                  </div>
                </div>
              </RecipeCard>
            ) : (
              <div className="empty-slot">
                <span className="muted">{t('plans.emptySlot')}</span>
                {draft && (
                  <button type="button" disabled={busy} onClick={() => onReplace(slot)}>{t('plans.choose')}</button>
                )}
              </div>
            )}
          </div>
        );
      })}
    </section>
  );
}

function AlternativesDialog({ planId, target, onClose, onChoose }: {
  planId: string;
  target: Target;
  onClose(): void;
  onChoose(alternative: AlternativeResponse): void;
}) {
  const { t } = useTranslation();
  const alternatives = useAsync(
    () => planApi.alternatives(planId, target.dayNo, target.variantNo, target.slot.mealNo),
    [planId, target.dayNo, target.variantNo, target.slot.mealNo],
  );
  return (
    <div className="overlay" role="dialog" aria-modal="true" onClick={onClose}>
      <div className="dialog stack" onClick={(e) => e.stopPropagation()}>
        <div className="row spread">
          <h2>{t('plans.alternativesTitle', { slot: t(`enums.slot.${target.slot.slot}`) })}</h2>
          <button type="button" className="link" onClick={onClose}>{t('common.cancel')}</button>
        </div>
        {alternatives.loading && !alternatives.data ? <Loading /> : (
          <Async state={alternatives}>
            {(list) => list.length === 0 ? <p className="muted">{t('plans.noAlternatives')}</p> : (
              <div className="cards">
                {list.map((alt) => (
                  <RecipeCard
                    key={alt.recipe.id}
                    recipe={alt.recipe}
                    footer={<button type="button" className="primary" onClick={() => onChoose(alt)}>{t('plans.select')}</button>}
                  >
                    <div className="small">
                      <MacroLine value={alt.nutrition} compact />
                      <div className="muted">
                        {t('plans.portion', { value: formatNumber(alt.portionMultiplier, 2) })}
                        {alt.costEur !== null && ` · ${formatEur(alt.costEur)}`}
                      </div>
                    </div>
                  </RecipeCard>
                ))}
              </div>
            )}
          </Async>
        )}
      </div>
    </div>
  );
}
