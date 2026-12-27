import { expect, it, vi } from 'vitest';
import { fireEvent, waitFor } from '@testing-library/react';
import { mockFetch } from '../test/http';

it('keeps URL language, recalculates through the API and gates each service on its consent', async () => {
  document.documentElement.lang = 'ru';
  localStorage.setItem('smartmeal.language', 'en');
  document.body.innerHTML = `<main class="publication">
    <article data-recipe="test"></article><input id="servings" type="number" min="1" max="100" disabled value="1">
    <div id="amounts">1 г</div><p id="portion-status"></p><aside hidden data-placement="recipe"></aside></main>`;
  let success = true;
  const calls = mockFetch({
    'GET /publication.json': { cmp: '00000000-0000-0000-0000-000000000000', analytics: 'G-TEST',
      ads: { enabled: true, client: 'ca-pub-0000000000000000', slots: { recipe: '12345' } } },
    'GET /api/v1/recipes/test/ingredients': () => success
      ? { body: [{ name: 'Лук', ingredientCode: 'onion', quantity: 50, unit: 'G', grams: 50 }] }
      : { status: 500 },
  });
  await import('./client');
  const input = document.querySelector('input')!;
  expect(input.disabled).toBe(false);
  fireEvent.change(input, { target: { value: '2' } });
  await waitFor(() => expect(document.getElementById('amounts')).toHaveTextContent('50 г'));
  expect(calls.at(-1)).toMatchObject({ url: '/api/v1/recipes/test/ingredients?servings=2',
    headers: { 'Accept-Language': 'ru' } });
  success = false;
  fireEvent.change(input, { target: { value: '3' } });
  await waitFor(() => expect(input.value).toBe('2'));
  expect(document.getElementById('amounts')).toHaveTextContent('50 г');
  const scripts = () => [...document.scripts].map(script => script.src);
  expect(scripts()).toEqual(['https://consent.cookiebot.com/uc.js']);
  window.Cookiebot = { consent: { statistics: true, marketing: false }, renew: vi.fn() };
  window.dispatchEvent(new Event('CookiebotOnConsentReady'));
  expect(scripts()).toHaveLength(2);
  expect(scripts()[1]).toContain('googletagmanager.com');
  expect(document.querySelector('aside')).toHaveAttribute('hidden');
  window.Cookiebot.consent.marketing = true;
  window.dispatchEvent(new Event('CookiebotOnAccept'));
  window.dispatchEvent(new Event('CookiebotOnAccept'));
  expect(scripts()).toHaveLength(3);
  expect(document.querySelectorAll('ins.adsbygoogle')).toHaveLength(1);
  vi.unstubAllGlobals();
});
