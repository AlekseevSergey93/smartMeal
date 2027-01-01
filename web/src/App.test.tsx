import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { App } from './App';
import { AuthProvider } from './auth/AuthContext';
import { mockFetch } from './test/http';
import { currentLanguage, setLanguage } from './i18n';

const jwt = (roles: string[]) => `h.${btoa(JSON.stringify({ sub: 'u1', roles }))}.s`;
const user = { id: 'u1', email: 'me@example.com', locale: 'ru' };
const signedOut = { 'POST /api/v1/auth/refresh': () => ({ status: 401 }) };
const plansPage = {
  'GET /api/v1/meal-plans': [],
  'GET /api/v1/me/preferences': { cuisines: [], mealsPerDay: 3, maxStores: 2, visitPenaltyEur: 3 },
  'GET /api/v1/me/daily-target': { kcal: 2000, protein: 120, fat: 70, carbs: 220, manual: false },
  'GET /api/v1/catalog/references': { cuisines: [], mealCategories: [], tags: [], equipment: [], ingredientCategories: [] },
};

function renderApp(path: string) {
  render(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider><App /></AuthProvider>
    </MemoryRouter>,
  );
}

beforeEach(() => setLanguage('en'));
afterEach(() => vi.unstubAllGlobals());

describe('App', () => {
  it('sends a guest from a private page to sign in', async () => {
    mockFetch(signedOut);
    renderApp('/plans');
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument();
  });

  it('signs in, switches to the account language and keeps the token in requests', async () => {
    const token = jwt(['USER']);
    const calls = mockFetch({
      ...signedOut,
      ...plansPage,
      'POST /api/v1/auth/login': { accessToken: token, tokenType: 'Bearer', expiresInSeconds: 900 },
      'GET /api/v1/me': user,
    });
    renderApp('/login');

    await userEvent.type(await screen.findByLabelText('Email'), 'me@example.com');
    await userEvent.type(screen.getByLabelText('Password'), 'secret-password');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByRole('heading', { name: 'Меню' })).toBeInTheDocument();
    expect(currentLanguage()).toBe('ru');
    await waitFor(() => {
      const plans = calls.find((c) => c.url === '/api/v1/meal-plans');
      expect(plans?.headers).toMatchObject({ Authorization: `Bearer ${token}`, 'Accept-Language': 'ru' });
    });
  });

  it('restores the session after a page reload from the refresh cookie', async () => {
    mockFetch({
      ...plansPage,
      'POST /api/v1/auth/refresh': { accessToken: jwt(['USER', 'ADMIN']), tokenType: 'Bearer', expiresInSeconds: 900 },
      'GET /api/v1/me': { ...user, locale: 'en' },
    });
    renderApp('/plans');

    expect(await screen.findByRole('heading', { name: 'Meal plans' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Moderation' })).toBeInTheDocument();
  });

  it('saves the store limit and wine preference separately from alcohol exclusions', async () => {
    const calls = mockFetch({
      ...plansPage,
      'POST /api/v1/auth/refresh': { accessToken: jwt(['USER']), tokenType: 'Bearer', expiresInSeconds: 900 },
      'GET /api/v1/me': { ...user, locale: 'en' },
      'GET /api/v1/me/profile': () => ({ status: 404 }),
      'GET /api/v1/me/allergies': { allergens: [] },
      'GET /api/v1/me/excluded-ingredient-categories': { categories: [] },
      'GET /api/v1/me/excluded-ingredients': [],
      'GET /api/v1/catalog/references': {
        ...plansPage['GET /api/v1/catalog/references'], ingredientCategories: [{ code: 'ALCOHOL', name: 'Alcohol' }],
      },
      'PUT /api/v1/me/preferences': ({ body }) => ({ body }),
      'PUT /api/v1/me/allergies': ({ body }) => ({ body }),
      'PUT /api/v1/me/excluded-ingredient-categories': ({ body }) => ({ body }),
      'PUT /api/v1/me/excluded-ingredients': [],
    });
    renderApp('/profile');

    const select = await screen.findByRole('combobox', { name: 'Max stores per purchase' });
    expect(select).toHaveValue('2');
    expect(within(select).getAllByRole('option').map((option) => option.textContent))
      .toEqual(['1', '2', '3', '4', '5']);
    await userEvent.selectOptions(select, '5');
    const wine = screen.getByRole('combobox', { name: /Dry wine for cooking/ });
    expect(wine).toHaveValue('STANDARD');
    await userEvent.selectOptions(wine, 'PREMIUM');
    await userEvent.click(within(select.closest('form')!).getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(calls.find((c) => c.method === 'PUT' && c.url === '/api/v1/me/preferences')?.body)
      .toMatchObject({ maxStores: 5, wineTier: 'PREMIUM' }));

    const alcohol = await screen.findByRole('button', { name: 'Alcohol' });
    await userEvent.click(alcohol);
    await userEvent.click(within(alcohol.closest('form')!).getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(calls.find((c) =>
      c.method === 'PUT' && c.url === '/api/v1/me/excluded-ingredient-categories')?.body)
      .toEqual({ categories: ['ALCOHOL'] }));
  });

  it('signs out on the server and returns to the guest view', async () => {
    const calls = mockFetch({
      ...plansPage,
      'POST /api/v1/auth/refresh': { accessToken: jwt(['USER']), tokenType: 'Bearer', expiresInSeconds: 900 },
      'GET /api/v1/me': { ...user, locale: 'en' },
      'POST /api/v1/auth/logout': () => ({ status: 204 }),
    });
    renderApp('/plans');

    await userEvent.click(await screen.findByRole('button', { name: 'Sign out' }));

    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument();
    expect(calls.some((c) => c.method === 'POST' && c.url === '/api/v1/auth/logout')).toBe(true);
  });

  it('shows a localized error for wrong credentials', async () => {
    mockFetch({ ...signedOut, 'POST /api/v1/auth/login': () => ({ status: 401, body: { detail: 'Invalid credentials' } }) });
    renderApp('/login');

    await userEvent.type(await screen.findByLabelText('Email'), 'me@example.com');
    await userEvent.type(screen.getByLabelText('Password'), 'wrong');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid email or password.');
  });
});
