import { afterEach, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AdminMatchesPage } from './AdminMatchesPage';
import { mockFetch } from '../test/http';
import { setLanguage } from '../i18n';

afterEach(() => vi.unstubAllGlobals());

it('shows recipe usage and lets a moderator find a replacement by name before confirming its code', async () => {
  await setLanguage('ru');
  const match = {
    id: 'm1', status: 'PENDING', nameOriginal: 'Paradisiotis Chicken Wings', nameEn: 'Paradisiotis Chicken Wings',
    storeCode: 'METRO', packQty: null, ingredientCode: 'chicken', ingredientName: 'Курица',
    confidence: 0.5, recipeCount: 123,
  };
  const calls = mockFetch({
    'GET /api/v1/admin/pricing/matches': { content: [match], page: 0, totalPages: 1 },
    'GET /api/v1/ingredients': { content: [{ code: 'chicken_wing', name: 'Куриное крыло' }] },
    'PUT /api/v1/admin/pricing/matches/m1': { ...match, status: 'CONFIRMED' },
  });
  render(<AdminMatchesPage />);
  expect(await screen.findByText(/Рецептов с этим ингредиентом 123/)).toBeVisible();
  const search = screen.getByRole('searchbox');
  await userEvent.type(search, 'крыло');
  await userEvent.click(await screen.findByRole('button', { name: /Куриное крыло/ }));
  expect(search).toHaveValue('chicken_wing');
  expect(calls.some(c => c.method === 'PUT')).toBe(false);
  await userEvent.click(screen.getByRole('button', { name: 'Подтвердить' }));
  await waitFor(() => expect(calls.find(c => c.method === 'PUT')?.body)
    .toEqual({ status: 'CONFIRMED', ingredientCode: 'chicken_wing' }));
});
