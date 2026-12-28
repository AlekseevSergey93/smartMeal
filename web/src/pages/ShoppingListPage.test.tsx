import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { ShoppingListPage } from './ShoppingListPage';
import { mockFetch } from '../test/http';
import type {
  CartOptionResponse, CartOptionsResponse, MissingItemResponse, ShoppingItemResponse, ShoppingListResponse,
} from '../api/types';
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

const missing: MissingItemResponse = {
  shoppingItemId: 'saffron', name: 'Saffron', grams: 2, reason: 'NO_OFFER', stores: [],
};

function option(entries: [string, string[], number][], savings: number | null,
                omitted: MissingItemResponse[] = []): CartOptionResponse {
  const total = entries.reduce((sum, [, , goods]) => sum + goods, 0);
  return {
    total, goods: total, storeCosts: 0, savings, missing: omitted,
    stores: entries.map(([name, products, goods]) => ({
      storeCode: name, storeName: name, online: true, feesExcluded: name.includes('Wolt'), goods, storeCost: 0,
      lines: products.map(product => ({
        shoppingItemId: product, itemName: product, grams: 100, productId: name + product,
        productName: name + ' ' + product, packGrams: 100, packs: 1,
        packPrice: goods / products.length, cost: goods / products.length, url: 'https://metro.example/p/1',
      })),
    })),
  };
}

function show(cart: Partial<CartOptionsResponse>) {
  const calls = mockFetch({
    'GET /api/v1/shopping-lists/l1': list(true),
    'PATCH /api/v1/shopping-lists/l1/items/chicken': list(false),
    'GET /api/v1/shopping-lists/l1/cart-options': {
      shoppingListId: 'l1', maxStores: 2, options: [], missing: [], comparison: [], searchLimited: false, ...cart,
    },
  });
  render(
    <MemoryRouter initialEntries={['/shopping/l1']}>
      <Routes><Route path="/shopping/:id" element={<ShoppingListPage />} /></Routes>
    </MemoryRouter>,
  );
  return calls;
}

beforeEach(() => setLanguage('en'));
afterEach(() => vi.unstubAllGlobals());

describe('ShoppingListPage', () => {
  it('shows the best price and groups limits that result in the same stores in Russian', async () => {
    await setLanguage('ru');
    show({
      maxStores: 4,
      options: [
        option([['METRO', ['Рис'], 80], ['Sklavenitis', ['Сыр'], 60], ['Fresh Market', ['Мята'], 40]], 20),
        option([['METRO', ['Рис', 'Мята'], 130], ['Sklavenitis', ['Сыр'], 60]], 10),
        option([['METRO', ['Рис', 'Мята', 'Сыр'], 200]], 0),
      ],
    });
    await userEvent.click(await screen.findByRole('button', { name: 'Найти самую выгодную закупку' }));
    const best = await screen.findByRole('button', { pressed: true });
    expect(best).toHaveTextContent(/3 магазина.*лимите до 4.*Лучшая цена.*180,00.*Экономия 20,00\s*€/);
    expect(best).toHaveTextContent(/METRO \+ Sklavenitis \+ Fresh Market/);
    expect(screen.getByRole('button', { name: /2 магазина/ })).toHaveTextContent(/190,00.*Экономия 10,00/);
    expect(screen.getByRole('button', { name: /1 магазин/ })).toHaveTextContent(/200,00/);
    expect(screen.getAllByText(/Экономия/)).toHaveLength(2);
  });

  it('keeps totals with different coverage separate from savings and switches the detailed purchase', async () => {
    await setLanguage('ru');
    const seeds: MissingItemResponse = { ...missing, name: 'Семечки', shoppingItemId: 'seeds', grams: 50,
      reason: 'OTHER_STORES', stores: ['Loizos'] };
    const common = option([['Metro', ['Рис', 'Сыр'], 10]], 0, [seeds, missing]);
    show({
      maxStores: 3, missing: [missing],
      options: [
        option([['Metro', ['Рис'], 2], ['Fresh', ['Сыр'], 4], ['Loizos', ['Семечки'], 1]], null, [missing]),
        option([['Metro', ['Рис', 'Сыр'], 10], ['Loizos', ['Семечки'], 1]], null, [missing]),
        common,
      ],
      comparison: [option([['Metro', ['Рис'], 2], ['Fresh', ['Сыр'], 4]], 4, [seeds, missing]), common],
    });
    await userEvent.click(await screen.findByRole('button', { name: 'Найти самую выгодную закупку' }));
    const best = await screen.findByRole('button', { pressed: true });
    expect(best).toHaveTextContent(/3 магазина.*3 из 4.*Больше всего позиций.*7,00/);
    expect(best).not.toHaveTextContent(/Экономия/);
    expect(screen.getByText(/Сравниваем только позиции из Metro/)).toHaveTextContent('2 из 4');
    expect(screen.getByText(/В каталогах магазинов/)).toBeVisible();
    await userEvent.click(screen.getAllByRole('button', { name: /1 магазин/ })[0]);
    expect(screen.getByText(/Есть в других магазинах/).closest('li')).toHaveTextContent(/Семечки.*50.*Loizos/);
    const split = screen.getByRole('button', { name: /Экономия 4,00/ });
    await userEvent.click(split);
    expect(split).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByText(/Вне сравнения/)).toHaveTextContent(/Семечки, Saffron/);
    expect(screen.getByText(/Состав покупки/)).toHaveTextContent(/2 магазина.*6,00/);
    expect(screen.queryByText(/Есть в других магазинах/)).not.toBeInTheDocument();
  });

  it('flags excluded fees and a timeout without claiming an optimum', async () => {
    show({ maxStores: 5, searchLimited: true, options: [
      option([['Sklavenitis (Wolt)', ['Eggs'], 10], ['B', ['Milk'], 7]], 1),
      option([['B', ['Eggs', 'Milk'], 18]], 0),
    ] });
    await userEvent.click(await screen.findByRole('button', { name: 'Find the cheapest purchase' }));
    expect(await screen.findByText(/reached its time limit/)).toBeVisible();
    expect(screen.getByText(/Wolt delivery and service fees are excluded/)).toBeVisible();
    expect(screen.getByRole('button', { pressed: true })).toHaveTextContent(/2 stores.*€17.00/);
    expect(screen.queryByText(/Best price|Same choice/)).not.toBeInTheDocument();
  });

  it('explains why even a single order is infeasible without quoting a zero price', async () => {
    show({ missing: [
      { ...missing, reason: 'MINIMUM_ORDER', stores: ['Market'] },
      { ...missing, shoppingItemId: 'rice', name: 'Rice', reason: 'UNKNOWN_PACK' },
    ] });
    await userEvent.click(await screen.findByRole('button', { name: 'Find the cheapest purchase' }));
    expect(await screen.findByText(/No cart could be built/)).toBeVisible();
    expect(screen.getByText(/Below the minimum order/)).toHaveTextContent('Market');
    expect(screen.getByText(/Pack weight/)).toBeVisible();
    expect(screen.queryByText(/€|Savings/)).not.toBeInTheDocument();
  });

  it('shows product links and clears the calculation after excluding an item', async () => {
    const calls = show({ options: [option([['METRO', ['Chicken breast'], 12.4]], 0, [missing])], missing: [missing] });
    expect(await screen.findByText('Check at home')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Find the cheapest purchase' }));
    expect(await screen.findByRole('link', { name: 'Open' })).toHaveAttribute('href', 'https://metro.example/p/1');
    expect(screen.getByText('Items 1 of 2')).toBeVisible();
    expect(screen.getByText('Saffron')).toBeInTheDocument();
    const [chicken] = screen.getAllByRole('checkbox');
    await userEvent.click(chicken);
    await waitFor(() => expect(calls.find((c) => c.method === 'PATCH')?.body).toEqual({ include: false }));
    await waitFor(() => expect(chicken).not.toBeChecked());
    expect(screen.queryByText('Saffron')).not.toBeInTheDocument();
  });
});
