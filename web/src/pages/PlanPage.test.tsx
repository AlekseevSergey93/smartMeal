import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { PlanPage } from './PlanPage';
import { mockFetch } from '../test/http';
import { plan, recipe, variant } from '../test/fixtures';
import { setLanguage } from '../i18n';

function renderPlan() {
  render(
    <MemoryRouter initialEntries={['/plans/p1']}>
      <Routes><Route path="/plans/:id" element={<PlanPage />} /></Routes>
    </MemoryRouter>,
  );
}

beforeEach(() => setLanguage('en'));
afterEach(() => vi.unstubAllGlobals());

describe('PlanPage', () => {
  it('shows the day options and chooses another one', async () => {
    const calls = mockFetch({
      'GET /api/v1/meal-plans/p1': plan([variant(1, true), variant(2, false)]),
      'PUT /api/v1/meal-plans/p1/days/1/selected-variant': plan([variant(1, false), variant(2, true)]),
    });
    renderPlan();

    expect(await screen.findByText('Moussaka 2')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Choose' }));

    await waitFor(() => expect(calls.at(-1)).toMatchObject({
      method: 'PUT', url: '/api/v1/meal-plans/p1/days/1/selected-variant', body: { variantNo: 2 },
    }));
    const option2 = screen.getByRole('heading', { name: 'Option 2' }).closest('section')!;
    expect(within(option2).getByText('Chosen')).toBeInTheDocument();
  });

  it('replaces a meal with an alternative card', async () => {
    let current = plan([variant(1, true)]);
    const calls = mockFetch({
      'GET /api/v1/meal-plans/p1': () => ({ body: current }),
      'GET /api/v1/meal-plans/p1/days/1/variants/1/meals/2/alternatives': [
        { portionMultiplier: 1.5, nutrition: { kcal: 600, protein: 40, fat: 20, carbs: 60 }, costEur: 4, distance: 0.1,
          recipe: recipe('r-alt', 'Souvlaki') },
      ],
      'PUT /api/v1/meal-plans/p1/days/1/variants/1/meals/2': () => {
        current = plan([variant(1, true)]);
        current.dayPlans[0].variants[0].meals[1].recipe = recipe('r-alt', 'Souvlaki');
        return { body: current.dayPlans[0].variants[0] };
      },
    });
    renderPlan();

    const dinner = (await screen.findByText('Moussaka 1')).closest('article')!;
    await userEvent.click(within(dinner).getByRole('button', { name: 'Replace' }));
    const dialog = await screen.findByRole('dialog');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Choose' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(calls.find((c) => c.method === 'PUT')).toMatchObject({ body: { recipeId: 'r-alt', portionMultiplier: 1.5 } });
    expect(await screen.findByText('Souvlaki')).toBeInTheDocument();
  });

  it('shows empty positions and the remainder of a manual day', async () => {
    mockFetch({ 'GET /api/v1/meal-plans/p1': plan([variant(1, false), variant(4, true, true)]) });
    renderPlan();

    const manual = (await screen.findByRole('heading', { name: 'Manual' })).closest('section')!;
    expect(within(manual).getByText('Manual omelette')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Confirm plan' })).toBeDisabled();
    expect(screen.getByText(/complete option for days 1/)).toBeVisible();
    expect(within(manual).getByText('Empty')).toBeInTheDocument();
    expect(within(manual).getByRole('button', { name: 'Pick a dish' })).toBeInTheDocument();
    expect(within(manual).getByText(/Remaining/)).toBeInTheDocument();
    expect(within(manual).getByText('price unknown')).toBeInTheDocument();
  });

  it('shows only chosen options of a confirmed plan, without editing', async () => {
    mockFetch({
      'GET /api/v1/meal-plans/p1': plan([variant(1, true), variant(2, false)], 'CONFIRMED'),
      'GET /api/v1/shopping-lists': [],
    });
    renderPlan();

    expect(await screen.findByText('Moussaka 1')).toBeInTheDocument();
    expect(screen.queryByText('Moussaka 2')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Replace' })).not.toBeInTheDocument();
    expect(await screen.findByText('The list is being built…')).toBeInTheDocument();
  });

  it('polls after confirmation until the shopping list is built', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      let built = false;
      const calls = mockFetch({
        'GET /api/v1/meal-plans/p1': plan([variant(1, true)]),
        'POST /api/v1/meal-plans/p1/confirm': plan([variant(1, true)], 'CONFIRMED'),
        'GET /api/v1/shopping-lists': () => ({
          body: built ? [{ id: 'l1', mealPlanId: 'p1', startDate: '2026-12-15', days: 1, createdAt: '' }] : [],
        }),
      });
      renderPlan();

      await userEvent.click(await screen.findByRole('button', { name: 'Confirm plan' }));
      expect(await screen.findByText('The list is being built…')).toBeInTheDocument();

      built = true; // the MealPlanSelected listener has finished
      await vi.advanceTimersByTimeAsync(2000);

      expect(await screen.findByRole('link', { name: /Shopping list/ })).toHaveAttribute('href', '/shopping/l1');
      expect(calls.filter((c) => c.url.startsWith('/api/v1/shopping-lists')).length).toBeGreaterThanOrEqual(2);
      expect(calls.find((c) => c.url.startsWith('/api/v1/shopping-lists'))?.url)
        .toBe('/api/v1/shopping-lists?mealPlanId=p1');
    } finally {
      vi.useRealTimers();
    }
  });
});
