import { useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../api/client';
import { catalogApi, meApi } from '../api/endpoints';
import {
  ACTIVITY_LEVELS, ALLERGENS, GOALS, SEXES,
  type Allergen, type CatalogReferences, type Cuisine, type DailyTargetResponse, type IngredientCategory,
  type IngredientRef, type Macros, type PreferencesResponse, type ProfileRequest,
} from '../api/types';
import { Async, ChipToggle, ErrorBox, MacroLine } from '../components/ui';
import { useAsync } from '../lib/useAsync';
import { useIngredientSearch } from '../lib/useIngredientSearch';

/** Saves a section and shows "Saved" / the error next to its button. */
function useSave() {
  const [error, setError] = useState<unknown>();
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);
  async function run(action: () => Promise<void>) {
    setBusy(true);
    setError(undefined);
    setSaved(false);
    try {
      await action();
      setSaved(true);
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
    }
  }
  return { error, saved, busy, run };
}

function SaveRow({ state }: { state: ReturnType<typeof useSave> }) {
  const { t } = useTranslation();
  return (
    <div className="row">
      <button type="submit" className="primary" disabled={state.busy}>{t('common.save')}</button>
      {state.saved && <span className="ok">{t('common.saved')}</span>}
      <ErrorBox error={state.error} />
    </div>
  );
}

export function ProfilePage() {
  const { t } = useTranslation();
  const references = useAsync(() => catalogApi.references(), []);
  const target = useAsync(() => meApi.dailyTarget().catch(notFoundAsNull), []);

  return (
    <div className="stack">
      <h1>{t('profile.title')}</h1>
      <ProfileSection onSaved={target.reload} />
      <section className="card">
        <h2>{t('profile.target')}</h2>
        <Async state={target}>
          {(value) => value
            ? <TargetEditor value={value} onChange={target.setData} onReset={target.reload} />
            : <p className="muted">{t('profile.missing')}</p>}
        </Async>
      </section>
      <Async state={references}>
        {(refs) => (
          <>
            <RestrictionsSection references={refs} />
            <PreferencesSection references={refs} />
          </>
        )}
      </Async>
    </div>
  );
}

/** No profile yet: the server answers 404 for the profile and the target. */
function notFoundAsNull(e: unknown): null {
  if (e instanceof ApiError && e.status === 404) return null;
  throw e;
}

const EMPTY_PROFILE: ProfileRequest = {
  sex: 'MALE', birthDate: '', heightCm: 175, weightKg: 75, activityLevel: 'MODERATE', goal: 'MAINTAIN',
};

function ProfileSection({ onSaved }: { onSaved(): void }) {
  const { t } = useTranslation();
  const profile = useAsync(() => meApi.profile().catch(notFoundAsNull), []);
  const [form, setForm] = useState<ProfileRequest>(EMPTY_PROFILE);
  const save = useSave();

  useEffect(() => {
    if (profile.data) {
      const { ageYears: _age, ...request } = profile.data;
      setForm(request);
    }
  }, [profile.data]);

  const set = <K extends keyof ProfileRequest>(key: K, value: ProfileRequest[K]) =>
    setForm((f) => ({ ...f, [key]: value }));

  function submit(e: FormEvent) {
    e.preventDefault();
    void save.run(async () => {
      profile.setData(await meApi.updateProfile(form));
      onSaved();
    });
  }

  return (
    <form className="card" onSubmit={submit}>
      <Async state={profile}>
        {(value) => (
          <>
            {!value && <p className="warning">{t('profile.missing')}</p>}
            {value && <p className="muted">{t('profile.age', { count: value.ageYears })}</p>}
            <div className="grid">
              <label>
                {t('profile.sex')}
                <select value={form.sex} onChange={(e) => set('sex', e.target.value as ProfileRequest['sex'])}>
                  {SEXES.map((s) => <option key={s} value={s}>{t(`enums.sex.${s}`)}</option>)}
                </select>
              </label>
              <label>
                {t('profile.birthDate')}
                <input type="date" required value={form.birthDate} onChange={(e) => set('birthDate', e.target.value)} />
              </label>
              <label>
                {t('profile.heightCm')}
                <input type="number" required min={100} max={250} step={0.1} value={form.heightCm}
                       onChange={(e) => set('heightCm', Number(e.target.value))} />
              </label>
              <label>
                {t('profile.weightKg')}
                <input type="number" required min={30} max={300} step={0.1} value={form.weightKg}
                       onChange={(e) => set('weightKg', Number(e.target.value))} />
              </label>
              <label>
                {t('profile.activityLevel')}
                <select value={form.activityLevel}
                        onChange={(e) => set('activityLevel', e.target.value as ProfileRequest['activityLevel'])}>
                  {ACTIVITY_LEVELS.map((a) => <option key={a} value={a}>{t(`enums.activity.${a}`)}</option>)}
                </select>
              </label>
              <label>
                {t('profile.goal')}
                <select value={form.goal} onChange={(e) => set('goal', e.target.value as ProfileRequest['goal'])}>
                  {GOALS.map((g) => <option key={g} value={g}>{t(`enums.goal.${g}`)}</option>)}
                </select>
              </label>
            </div>
            <SaveRow state={save} />
          </>
        )}
      </Async>
    </form>
  );
}

function TargetEditor({ value, onChange, onReset }: {
  value: DailyTargetResponse;
  onChange(value: DailyTargetResponse): void;
  onReset(): void;
}) {
  const { t } = useTranslation();
  const [editing, setEditing] = useState(false);
  const [form, setForm] = useState<Macros>(value);
  const save = useSave();

  useEffect(() => setForm(value), [value]);

  function submit(e: FormEvent) {
    e.preventDefault();
    void save.run(async () => {
      onChange(await meApi.overrideDailyTarget(form));
      setEditing(false);
    });
  }

  function reset() {
    void save.run(async () => {
      await meApi.resetDailyTarget();
      onReset();
    });
  }

  return (
    <div className="stack">
      <p>
        <MacroLine value={value} />{' '}
        <small className="muted">({t(value.manual ? 'profile.targetManual' : 'profile.targetAuto')})</small>
      </p>
      {editing ? (
        <form onSubmit={submit} className="stack">
          <MacroInputs value={form} onChange={setForm} />
          <div className="row">
            <SaveRow state={save} />
            <button type="button" onClick={() => setEditing(false)}>{t('common.cancel')}</button>
          </div>
        </form>
      ) : (
        <div className="row">
          <button type="button" onClick={() => setEditing(true)}>{t('profile.overrideTarget')}</button>
          {value.manual && <button type="button" onClick={reset} disabled={save.busy}>{t('profile.resetTarget')}</button>}
          <ErrorBox error={save.error} />
        </div>
      )}
    </div>
  );
}

export function MacroInputs({ value, onChange }: { value: Macros; onChange(value: Macros): void }) {
  const { t } = useTranslation();
  const field = (key: keyof Macros, min: number, max: number, step: number) => (
    <label key={key}>
      {t(`macros.${key}`)}
      <input type="number" required min={min} max={max} step={step} value={value[key]}
             onChange={(e) => onChange({ ...value, [key]: Number(e.target.value) })} />
    </label>
  );
  return (
    <div className="grid">
      {field('kcal', 500, 10000, 1)}
      {field('protein', 0, 1000, 0.1)}
      {field('fat', 0, 1000, 0.1)}
      {field('carbs', 0, 2000, 0.1)}
    </div>
  );
}

function RestrictionsSection({ references }: { references: CatalogReferences }) {
  const { t } = useTranslation();
  const restrictions = useAsync(async () => {
    const [allergies, categories, ingredients] = await Promise.all([
      meApi.allergies(), meApi.excludedCategories(), meApi.excludedIngredients(),
    ]);
    return { allergens: allergies.allergens, categories: categories.categories, ingredients };
  }, []);
  const [allergens, setAllergens] = useState<Allergen[]>([]);
  const [categories, setCategories] = useState<IngredientCategory[]>([]);
  const [ingredients, setIngredients] = useState<IngredientRef[]>([]);
  const save = useSave();

  useEffect(() => {
    if (!restrictions.data) return;
    setAllergens(restrictions.data.allergens);
    setCategories(restrictions.data.categories);
    setIngredients(restrictions.data.ingredients);
  }, [restrictions.data]);

  const categoryName = (code: string) => references.ingredientCategories.find((c) => c.code === code)?.name ?? code;

  function submit(e: FormEvent) {
    e.preventDefault();
    void save.run(async () => {
      const [a, c, i] = await Promise.all([
        meApi.replaceAllergies(allergens),
        meApi.replaceExcludedCategories(categories),
        meApi.replaceExcludedIngredients(ingredients.map((x) => x.code)),
      ]);
      restrictions.setData({ allergens: a.allergens, categories: c.categories, ingredients: i });
    });
  }

  return (
    <form className="card" onSubmit={submit}>
      <h2>{t('profile.restrictions')}</h2>
      <Async state={restrictions}>
        {() => (
          <>
            <h3>{t('profile.allergies')}</h3>
            <ChipToggle options={ALLERGENS} selected={allergens} label={(a) => t(`enums.allergen.${a}`)}
                        onChange={setAllergens} />
            <h3>{t('profile.excludedCategories')}</h3>
            <ChipToggle options={references.ingredientCategories.map((c) => c.code as IngredientCategory)}
                        selected={categories} label={categoryName} onChange={setCategories} />
            <h3>{t('profile.excludedIngredients')}</h3>
            <IngredientPicker selected={ingredients} onChange={setIngredients} />
            <SaveRow state={save} />
          </>
        )}
      </Async>
    </form>
  );
}

function IngredientPicker({ selected, onChange }: { selected: IngredientRef[]; onChange(next: IngredientRef[]): void }) {
  const { t } = useTranslation();
  const [query, setQuery] = useState('');
  const found = useIngredientSearch(query);

  const add = (ingredient: IngredientRef) => {
    if (!selected.some((s) => s.code === ingredient.code)) onChange([...selected, ingredient]);
    setQuery('');
  };

  return (
    <div className="stack">
      <div className="chips">
        {selected.map((i) => (
          <button key={i.code} type="button" className="chip on" title="×"
                  onClick={() => onChange(selected.filter((s) => s.code !== i.code))}>
            {i.name} ×
          </button>
        ))}
      </div>
      <input type="search" placeholder={t('profile.ingredientSearch')} value={query}
             onChange={(e) => setQuery(e.target.value)} />
      {found.length > 0 && (
        <ul className="suggestions">
          {found.map((i) => (
            <li key={i.code}><button type="button" className="link" onClick={() => add(i)}>{i.name}</button></li>
          ))}
        </ul>
      )}
    </div>
  );
}

function PreferencesSection({ references }: { references: CatalogReferences }) {
  const { t } = useTranslation();
  const preferences = useAsync(() => meApi.preferences(), []);
  const [form, setForm] = useState<PreferencesResponse>();
  const save = useSave();

  useEffect(() => {
    if (preferences.data) setForm(preferences.data);
  }, [preferences.data]);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!form) return;
    void save.run(async () => preferences.setData(await meApi.updatePreferences(form)));
  }

  return (
    <form className="card" onSubmit={submit}>
      <h2>{t('profile.preferences')}</h2>
      <Async state={preferences}>
        {() => form && (
          <>
            <h3>{t('profile.cuisines')}</h3>
            <small className="muted">{t('profile.cuisinesHint')}</small>
            <ChipToggle options={references.cuisines.map((c) => c.code as Cuisine)} selected={form.cuisines}
                        label={(code) => references.cuisines.find((c) => c.code === code)?.name ?? code}
                        onChange={(cuisines) => setForm({ ...form, cuisines })} />
            <div className="grid">
              <label>
                {t('profile.mealsPerDay')}
                <input type="number" required min={1} max={6} value={form.mealsPerDay}
                       onChange={(e) => setForm({ ...form, mealsPerDay: Number(e.target.value) })} />
              </label>
              <label>
                {t('profile.maxStores')}
                <select value={form.maxStores}
                        onChange={(e) => setForm({ ...form, maxStores: Number(e.target.value) })}>
                  {[1, 2, 3, 4, 5].map((count) => <option key={count} value={count}>{count}</option>)}
                </select>
              </label>
              <label>
                {t('profile.wineTier')}
                <select value={form.wineTier ?? 'STANDARD'}
                        onChange={(e) => setForm({ ...form, wineTier: e.target.value as PreferencesResponse['wineTier'] })}>
                  {(['ECONOMY', 'STANDARD', 'PREMIUM'] as const).map(tier =>
                    <option key={tier} value={tier}>{t(`profile.wineTiers.${tier}`)}</option>)}
                </select>
                <small className="muted">{t('profile.wineHint')}</small>
              </label>
              <label>
                {t('profile.visitPenalty')}
                <input type="number" required min={0} max={100} step={0.01} value={form.visitPenaltyEur}
                       onChange={(e) => setForm({ ...form, visitPenaltyEur: Number(e.target.value) })} />
              </label>
            </div>
            <SaveRow state={save} />
          </>
        )}
      </Async>
    </form>
  );
}
