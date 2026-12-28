import { useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../api/client';
import { catalogApi, meApi, planApi } from '../api/endpoints';
import type { Cuisine, GenerateMealPlanRequest, Macros } from '../api/types';
import { Async, ChipToggle, ErrorBox } from '../components/ui';
import { formatDate, today } from '../lib/format';
import { useAsync } from '../lib/useAsync';
import { MacroInputs } from './ProfilePage';
import { event } from '../publication/measurement';

const PERIODS = [1, 3, 7];

export function PlansPage() {
  const { t } = useTranslation();
  const plans = useAsync(() => planApi.list(), []);

  return (
    <div className="stack">
      <h1>{t('plans.title')}</h1>
      <GenerateForm />
      <section className="card">
        <Async state={plans}>
          {(list) => list.length === 0 ? <p className="muted">{t('plans.empty')}</p> : (
            <ul className="list">
              {list.map((p) => (
                <li key={p.id} className="row spread">
                  <span>
                    {formatDate(p.startDate)} · {t('plans.daysCount', { count: p.days })}
                    {' · '}<span className={p.status === 'CONFIRMED' ? 'ok' : 'muted'}>
                      {t(`enums.planStatus.${p.status}`)}
                    </span>
                  </span>
                  <Link to={`/plans/${p.id}`}>{t('plans.open')}</Link>
                </li>
              ))}
            </ul>
          )}
        </Async>
      </section>
    </div>
  );
}

/** Defaults come from the profile on the server: only explicitly changed parameters are sent. */
function GenerateForm() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const defaults = useAsync(async () => {
    const [preferences, target, references] = await Promise.all([
      meApi.preferences(),
      meApi.dailyTarget().catch((e) => {
        if (e instanceof ApiError && e.status === 404) return null;
        throw e;
      }),
      catalogApi.references(),
    ]);
    return { preferences, target, references };
  }, []);

  const [days, setDays] = useState(7);
  const [startDate, setStartDate] = useState(today());
  const [mealsPerDay, setMealsPerDay] = useState(3);
  const [budget, setBudget] = useState('');
  const [cuisines, setCuisines] = useState<Cuisine[]>([]);
  const [customTarget, setCustomTarget] = useState(false);
  const [target, setTarget] = useState<Macros>({ kcal: 2000, protein: 100, fat: 70, carbs: 250 });
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!defaults.data) return;
    setMealsPerDay(defaults.data.preferences.mealsPerDay);
    setCuisines(defaults.data.preferences.cuisines);
    if (defaults.data.target) {
      const { manual: _manual, ...macros } = defaults.data.target;
      setTarget(macros);
    }
  }, [defaults.data]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(undefined);
    const request: GenerateMealPlanRequest = {
      days,
      startDate,
      mealsPerDay,
      cuisines,
      budgetEur: budget ? Number(budget) : undefined,
      target: customTarget ? target : undefined,
    };
    try {
      const plan = await planApi.generate(request);
      event('generate_meal_plan');
      navigate(`/plans/${plan.id}`);
    } catch (err) {
      setError(err);
      setBusy(false);
    }
  }

  return (
    <form className="card stack" onSubmit={submit}>
      <h2>{t('plans.new')}</h2>
      <Async state={defaults}>
        {({ target: dailyTarget, references }) => (
          <>
            {!dailyTarget && !customTarget && (
              <p className="warning">{t('plans.needProfile')} <Link to="/profile">{t('nav.profile')}</Link></p>
            )}
            <div className="grid">
              <label>
                {t('plans.days')}
                <select value={days} onChange={(e) => setDays(Number(e.target.value))}>
                  {PERIODS.map((d) => <option key={d} value={d}>{d}</option>)}
                </select>
              </label>
              <label>
                {t('plans.startDate')}
                <input type="date" required value={startDate} onChange={(e) => setStartDate(e.target.value)} />
              </label>
              <label>
                {t('plans.mealsPerDay')}
                <input type="number" required min={1} max={6} value={mealsPerDay}
                       onChange={(e) => setMealsPerDay(Number(e.target.value))} />
              </label>
              <label>
                {t('plans.budget')}
                <input type="number" min={0.01} max={100000} step={0.01} value={budget}
                       onChange={(e) => setBudget(e.target.value)} />
                <small className="muted">{t('plans.budgetHint')}</small>
              </label>
            </div>
            <h3>{t('plans.cuisines')}</h3>
            <small className="muted">{t('plans.cuisinesHint')}</small>
            <ChipToggle options={references.cuisines.map((c) => c.code as Cuisine)} selected={cuisines}
                        label={(code) => references.cuisines.find((c) => c.code === code)?.name ?? code}
                        onChange={setCuisines} />
            <label className="inline">
              <input type="checkbox" checked={customTarget} onChange={(e) => setCustomTarget(e.target.checked)} />
              {t('plans.customTarget')}
            </label>
            {customTarget && <MacroInputs value={target} onChange={setTarget} />}
            <ErrorBox error={error} />
            <div>
              <button type="submit" className="primary" disabled={busy || (!dailyTarget && !customTarget)}>
                {t(busy ? 'plans.generating' : 'plans.generate')}
              </button>
            </div>
          </>
        )}
      </Async>
    </form>
  );
}
