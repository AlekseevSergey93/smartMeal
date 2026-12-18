import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { ShoppingListPage } from './ShoppingListPage';
import { mockFetch } from '../test/http';
import type { ShoppingItemResponse, ShoppingListResponse } from '../api/types';
import { setLanguage } from '../i18n';

const item = (id: string, name: string, include: boolean, staple = false): ShoppingItemResponse => ({
  id, ingredientCode: id, name, category: null, quantity: 1.5, unit: 'KG', grams: 1500,
  amountIncomplete: false, staple, include,
});

const list = (chickenIncluded: boolean): ShoppingListResponse => ({
  id: 'l1', mealPlanId: 'p1', startDate: '2026-12-15', days: 7, createdAt: '2026-12-15T10:00:00Z',
  items: [item('chicken', 'Chicken breast', chickenIncluded)],
  staples: [item('salt', 'Salt', false, true)],
});

beforeEach(() => setLanguage('en'));
afterEach(() => vi.unstubAllGlobals());

describe('ShoppingListPage', () => {
  it('labels a Wolt total that excludes delivery and service fees', async () => {
    mockFetch({
      'GET /api/v1/shopping-lists/l1': list(true),
      'GET /api/v1/shopping-lists/l1/cart-options': {
        shoppingListId: 'l1', maxStores: 1, missing: [],
        options: [{ total: 18, goods: 18, storeCosts: 0, savings: 0, stores: [{
          storeCode: 'SKLAVENITIS_WOLT_YPSONAS', storeName: 'Sklavenitis Ypsonas (Wolt)',
          online: true, feesExcluded: true, goods: 18, storeCost: 0, lines: [],
        }] }],
      },
    });
    render(
      <MemoryRouter initialEntries={['/shopping/l1']}>
        <Routes><Route path="/shopping/:id" element={<ShoppingListPage />} /></Routes>
      </MemoryRouter>,
    );
    await userEvent.click(await screen.findByRole('button', { name: 'Find the cheapest purchase' }));
    expect(await screen.findByText(/Wolt delivery and service fees are excluded/)).toBeVisible();
  });

  it('excludes an item and shows cart options with links and savings', async () => {
    const calls = mockFetch({
      'GET /api/v1/shopping-lists/l1': list(true),
      'PATCH /api/v1/shopping-lists/l1/items/chicken': list(false),
      'GET /api/v1/shopping-lists/l1/cart-options': {
        shoppingListId: 'l1', maxStores: 2, missing: [{ shoppingItemId: 'x', name: 'Saffron' }],
        options: [{
          total: 12.4, goods: 9.9, storeCosts: 2.5, savings: 3.1,
          stores: [{
            storeCode: 'METRO', storeName: 'METRO', online: false, goods: 9.9, storeCost: 2.5,
            lines: [{ shoppingItemId: 'salt', itemName: 'Salt', grams: 500, productId: 'pr1', productName: 'Sea salt 500g',
              packGrams: 500, packs: 1, packPrice: 9.9, cost: 9.9, url: 'https://metro.example/p/1' }],
          }],
        }],
      },
    });
    render(
      <MemoryRouter initialEntries={['/shopping/l1']}>
        <Routes><Route path="/shopping/:id" element={<ShoppingListPage />} /></Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText('Check at home')).toBeInTheDocument();
    const [chicken] = await screen.findAllByRole('checkbox');
    await userEvent.click(chicken);
    await waitFor(() => expect(calls.find((c) => c.method === 'PATCH')?.body).toEqual({ include: false }));
    await waitFor(() => expect(chicken).not.toBeChecked());

    await userEvent.click(screen.getByRole('button', { name: 'Find the cheapest purchase' }));
    expect(await screen.findByText(/Savings/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Open' })).toHaveAttribute('href', 'https://metro.example/p/1');
    expect(screen.getByText(/cart covers 1 of 2 items/)).toBeVisible();
    expect(screen.getByText('Saffron')).toBeInTheDocument();
  });
});
