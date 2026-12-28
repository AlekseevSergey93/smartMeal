import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { setLanguage } from '../i18n';
import { mockFetch } from '../test/http';
import { ConsentControls } from './ConsentControls';
import { appPage, event, setStatistics } from './measurement';

const key = 'smartmeal.analytics-consent';
const local = { cmp: 'local', analytics: 'G-TEST' };
const choice = { stream: 'G-TEST', version: 1, language: 'en', time: Date.now(), allow: true };

beforeEach(async () => {
  await setLanguage('en');
  localStorage.removeItem(key);
  mockFetch({ 'GET /publication.json': local });
  appPage('/recipes');
});

afterEach(() => {
  appPage('');
  setStatistics('G-TEST', false);
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it.each([
  { cmp: '', analytics: '', ads: { enabled: false, client: 'ca-pub-0000000000000000', slots: {} } },
  { cmp: '', analytics: 'G-TEST' },
  { cmp: 'local', analytics: 'GTM-TEST' },
  { cmp: 'unsupported', analytics: 'G-TEST' },
  null,
])('fails closed without active valid settings %j', async settings => {
  mockFetch(settings ? { 'GET /publication.json': settings } : {});
  const { container } = render(<ConsentControls />);
  await act(async () => {});
  expect(container).toBeEmptyDOMElement();
  expect(document.querySelector('script[src*="googlesyndication.com"]')).toBeNull();
  expect(window.adsbygoogle).toBeUndefined();
  expect(event('open_planner')).toBe(false);
});

it.each([
  'broken',
  JSON.stringify({ ...choice, time: Date.now() - 181 * 86400_000 }),
  JSON.stringify({ ...choice, version: 0 }),
  JSON.stringify({ ...choice, stream: 'G-OTHER' }),
  JSON.stringify({ ...choice, allow: 'true' }),
])('asks again if consent is invalid, obsolete or for another stream', async stored => {
  localStorage.setItem(key, stored);
  render(<ConsentControls />);
  expect(await screen.findByText('Allow analytics')).toBeVisible();
  expect(event('open_planner')).toBe(false);
});

it('works with blocked storage and keeps analytics off on refusal', async () => {
  vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => { throw Error('blocked'); });
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw Error('blocked'); });
  render(<ConsentControls />);
  fireEvent.click(await screen.findByText('Decline analytics'));
  expect(screen.queryByRole('region')).toBeNull();
  expect(event('change_servings')).toBe(false);
});

it('allows dismissal without consent and reopening from the footer', async () => {
  render(<ConsentControls />);
  fireEvent.click(await screen.findByRole('button', { name: 'Close' }));
  expect(localStorage.getItem(key)).toBeNull();
  expect(event('open_planner')).toBe(false);
  fireEvent.click(screen.getByText('Cookie settings'));
  fireEvent.keyDown(screen.getByRole('region'), { key: 'Escape' });
  expect(screen.queryByRole('region')).toBeNull();
  expect(screen.getByText('Cookie settings')).toHaveFocus();
});

it('shares the choice across languages, supports withdrawal, expiry and changes from other tabs', async () => {
  const { unmount } = render(<ConsentControls />);
  fireEvent.click(await screen.findByText('Decline analytics'));
  expect(JSON.parse(localStorage.getItem(key)!)).toMatchObject({ language: 'en', allow: false });
  expect(event('open_planner')).toBe(false);
  unmount();
  await setLanguage('ru');
  render(<ConsentControls />);
  const button = await screen.findByText('Настройки cookies');
  expect(screen.queryByRole('region')).toBeNull();
  fireEvent.click(button);
  expect(screen.getByRole('region')).toHaveFocus();
  expect(screen.getByText('Сейчас статистика выключена.')).toBeVisible();
  expect(screen.getByText('Конфиденциальность')).toHaveAttribute('href', '/ru/privacy');
  fireEvent.click(screen.getByText('Разрешить статистику'));
  expect(button).toHaveFocus();
  expect(JSON.parse(localStorage.getItem(key)!)).toMatchObject({ language: 'ru', allow: true });
  expect(event('open_planner')).toBe(true);
  document.cookie = '_ga=abc; path=/';
  document.cookie = '_ga_TEST=abc; path=/';
  fireEvent.click(button);
  fireEvent.click(screen.getByText('Отклонить статистику'));
  expect(document.cookie).not.toContain('_ga');
  expect(window['ga-disable-G-TEST']).toBe(true);
  expect(event('open_planner')).toBe(false);
  localStorage.setItem(key, JSON.stringify(choice));
  fireEvent(window, new StorageEvent('storage', { key }));
  expect(event('open_planner')).toBe(true);
  expect(document.scripts).toHaveLength(1);
  expect(window.dataLayer?.filter(c => c[1] === 'page_view')).toHaveLength(1);
  localStorage.removeItem(key);
  fireEvent(window, new StorageEvent('storage', { key }));
  await waitFor(() => expect(screen.getByRole('region')).toBeVisible());
  expect(event('open_planner')).toBe(false);
});
