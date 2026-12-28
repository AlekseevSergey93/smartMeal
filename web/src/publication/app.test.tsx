import { StrictMode } from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { App } from '../App';
import { AuthProvider } from '../auth/AuthContext';
import { setLanguage } from '../i18n';
import { plan, recipe, variant } from '../test/fixtures';
import { mockFetch } from '../test/http';
import { appPage, setStatistics } from './measurement';

const token = { accessToken: 'h.' + btoa(JSON.stringify({ roles: ['USER'] })) + '.s' };
const base = {
  'GET /publication.json': { cmp: 'local', analytics: 'G-TEST' },
  'POST /api/v1/auth/refresh': token,
  'GET /api/v1/me': { email: 'private@example.test', locale: 'en' },
  'GET /api/v1/me/preferences': { cuisines: [], mealsPerDay: 2 },
  'GET /api/v1/me/daily-target': { kcal: 2000, protein: 130, fat: 70, carbs: 200, manual: false },
  'GET /api/v1/catalog/references': { cuisines: [], mealCategories: [], tags: [], equipment: [], ingredientCategories: [] },
};
const events = () => window.dataLayer?.filter(c => c[0] === 'event').map(c => c[1]) ?? [];

async function start(path: string) {
  render(<StrictMode><MemoryRouter initialEntries={[path]}><AuthProvider><App /></AuthProvider></MemoryRouter></StrictMode>);
  const allow = await screen.findByText('Allow analytics');
  expect(events()).toEqual([]);
  fireEvent.click(allow);
}

beforeEach(async () => {
  await setLanguage('en');
  localStorage.removeItem('smartmeal.analytics-consent');
});
afterEach(() => {
  vi.restoreAllMocks();
  appPage('');
  setStatistics('G-TEST', false);
  if (window.dataLayer) window.dataLayer.length = 0;
  vi.unstubAllGlobals();
});

it('counts catalog views, generation, confirmation and the new list once, with sanitized URLs', async () => {
  const draft = plan([variant(1, true)]);
  const confirmed = plan([variant(1, true)], 'CONFIRMED');
  let fail = true;
  let ready = false;
  mockFetch({
    ...base,
    'GET /api/v1/recipes': { content: [], totalPages: 0 },
    'GET /api/v1/meal-plans': [confirmed],
    'POST /api/v1/meal-plans': () => fail ? { status: 422 } : { body: draft },
    'GET /api/v1/meal-plans/p1': () => ({ body: ready ? confirmed : draft }),
    'POST /api/v1/meal-plans/p1/confirm': () => fail ? { status: 409 } : { body: confirmed },
    'GET /api/v1/shopping-lists': () => ready ? { body: [{ id: 'list-private', mealPlanId: 'p1' }] } : { status: 500 },
  });
  vi.spyOn(document, 'referrer', 'get').mockReturnValue('https://example.test/plans/secret?search=private');
  await start('/recipes?q=private&cuisine=private');
  expect(events()).toEqual(['page_view']);
  fireEvent.click(screen.getByRole('button', { name: 'Search' }));
  fireEvent.click(screen.getByRole('link', { name: 'Meal plans' }));
  const generate = await screen.findByText('Generate');
  fireEvent.change(screen.getByLabelText(/Budget for/), { target: { value: '874' } });
  fireEvent.click(generate);
  await screen.findByRole('alert');
  expect(events()).toEqual(['page_view', 'open_planner']);
  fail = false;
  fireEvent.click(generate);
  const confirm = await screen.findByText('Confirm plan');
  fail = true;
  fireEvent.click(confirm);
  await screen.findByRole('alert');
  expect(events().at(-1)).toBe('generate_meal_plan');
  fail = false;
  fireEvent.click(confirm);
  const retry = await screen.findByText('Retry');
  expect(events().at(-1)).toBe('confirm_meal_plan');
  ready = true;
  fireEvent.click(retry);
  await screen.findByRole('link', { name: /Shopping list/ });
  fireEvent.click(screen.getAllByRole('link', { name: 'Meal plans' })[0]);
  fireEvent.click(await screen.findByRole('link', { name: 'Open' }));
  await screen.findByRole('link', { name: /Shopping list/ });
  expect(events()).toEqual(['page_view', 'open_planner', 'generate_meal_plan', 'confirm_meal_plan', 'shopping_list_ready']);
  expect(JSON.stringify(window.dataLayer)).not.toMatch(/secret|private|p1|874|Porridge|Moussaka|\?q=/);
  expect(window.dataLayer?.filter(c => c[0] === 'set').map(c => c[1].page_location))
    .toEqual([location.origin + '/recipes', location.origin + '/plans']);
  expect(document.scripts).toHaveLength(1);
});

it('counts an unpublished recipe and only successful serving changes', async () => {
  const id = '12345678-302e-423f-9210-b4db601b8234';
  mockFetch({
    ...base,
    ['GET /api/v1/recipes/' + id]: { ...recipe(id, 'Porridge'), allergens: [], equipment: [], steps: [] },
    ['GET /api/v1/recipes/' + id + '/ingredients']: ({ url }) =>
      url.endsWith('=3') ? { status: 500 } : { body: [] },
  });
  await start('/recipes/' + id);
  const field = await screen.findByRole('spinbutton');
  await waitFor(() => expect(events()).toEqual(['page_view']));
  fireEvent.change(field, { target: { value: '2' } });
  await waitFor(() => expect(events()).toEqual(['page_view', 'change_servings']));
  fireEvent.change(field, { target: { value: '3' } });
  await screen.findByRole('alert');
  expect(events()).toEqual(['page_view', 'change_servings']);
});

it('records a successful registration without account details or a page view', async () => {
  mockFetch({
    ...base,
    'POST /api/v1/auth/refresh': () => ({ status: 401 }),
    'POST /api/v1/users': {},
    'POST /api/v1/auth/login': token,
  });
  await start('/register');
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'private@example.test' } });
  fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'password-secret' } });
  fireEvent.click(screen.getByRole('button', { name: 'Sign up' }));
  await screen.findByText('Profile and goal');
  expect(events()).toEqual(['sign_up']);
  expect(window['ga-disable-G-TEST']).toBe(true);
  expect(JSON.stringify(window.dataLayer)).not.toMatch(/private|secret|profile/);
});

it('does not track private screens or an intermediate redirect to a published recipe', () => {
  setStatistics('G-TEST', true);
  for (const path of ['/admin/matches', '/login', '/profile', '/shopping', '/shopping/private',
    '/recipes/82bf6795-cca8-4e84-9d99-a6af6aca0aa7']) {
    appPage(path);
    expect(window['ga-disable-G-TEST']).toBe(true);
  }
  expect(events()).toEqual([]);
  appPage('/recipes');
  appPage('/recipes');
  expect(window['ga-disable-G-TEST']).toBe(false);
  expect(events()).toEqual(['page_view']);
});
