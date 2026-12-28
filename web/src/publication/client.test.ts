import { expect, it, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';
import { mockFetch } from '../test/http';

it('keeps URL language, recalculates through the API and never enables ads with local consent', async () => {
  document.documentElement.lang = 'ru';
  localStorage.setItem('smartmeal.language', 'en');
  document.head.innerHTML = '<link rel="canonical" href="https://example.test/ru/recipes/test">';
  document.body.innerHTML = `<main class="publication">
    <article data-recipe="test"></article><input id="servings" type="number" min="1" max="100" disabled value="1">
    <div id="amounts">1 г</div><p id="portion-status"></p><aside hidden data-placement="recipe"></aside>
    <button data-plan>Меню</button></main><footer><div id="consent"></div></footer>`;
  let success = true;
  const calls = mockFetch({
    'GET /publication.json': { cmp: 'local', analytics: 'G-TEST',
      ads: { enabled: true, client: 'ca-pub-0000000000000000', slots: { recipe: '12345' } } },
    'GET /api/v1/recipes/test/ingredients': () => success
      ? { body: [{ name: 'Лук', ingredientCode: 'onion', quantity: 50, unit: 'G', grams: 50 }] }
      : { status: 500 },
  });
  await import('./client');
  const input = document.querySelector('input')!;
  expect(input.disabled).toBe(false);
  const accept = await screen.findByRole('button', { name: 'Разрешить статистику' });
  expect(document.scripts).toHaveLength(0);
  expect(window.dataLayer).toBeUndefined();
  fireEvent.click(accept);
  expect(document.scripts).toHaveLength(1);
  expect(document.scripts[0].src).toBe('https://www.googletagmanager.com/gtag/js?id=G-TEST');
  fireEvent.click(screen.getByText('Меню'));
  fireEvent.change(input, { target: { value: '2' } });
  await waitFor(() => expect(document.getElementById('amounts')).toHaveTextContent('50 г'));
  expect(calls.at(-1)).toMatchObject({ url: '/api/v1/recipes/test/ingredients?servings=2',
    headers: { 'Accept-Language': 'ru' } });
  success = false;
  fireEvent.change(input, { target: { value: '3' } });
  await waitFor(() => expect(input.value).toBe('2'));
  expect(document.getElementById('amounts')).toHaveTextContent('50 г');
  expect(window.dataLayer?.filter(c => c[0] === 'event').map(c => c[1]))
    .toEqual(['page_view', 'open_planner', 'change_servings']);
  expect(document.querySelector('aside')).toHaveAttribute('hidden');
  expect(document.querySelectorAll('ins.adsbygoogle')).toHaveLength(0);
  vi.unstubAllGlobals();
});
