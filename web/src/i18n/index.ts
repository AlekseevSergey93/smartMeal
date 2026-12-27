import i18n from 'i18next';
import { initReactI18next } from 'react-i18next';
import en from './en';
import ru from './ru';
import type { Locale } from '../api/types';

export const LANGUAGES: Locale[] = ['ru', 'en'];
const STORAGE_KEY = 'smartmeal.language';

export function normalizeLanguage(value: string | null | undefined): Locale | null {
  const code = value?.slice(0, 2).toLowerCase();
  return LANGUAGES.find((l) => l === code) ?? null;
}

function initialLanguage(): Locale {
  if (typeof document === 'undefined') return 'en';
  if (document.querySelector('main.publication')) return normalizeLanguage(document.documentElement.lang) ?? 'en';
  let stored: string | null = null;
  try {
    stored = localStorage.getItem(STORAGE_KEY);
  } catch {
    // storage may be unavailable (private mode): fall back to the browser language
  }
  return normalizeLanguage(stored) ?? normalizeLanguage(navigator.language) ?? 'en';
}

/** Switches the UI language; the API receives it in Accept-Language with the next request. */
export function setLanguage(language: Locale): Promise<unknown> {
  try {
    localStorage.setItem(STORAGE_KEY, language);
  } catch {
    // not critical: only the choice is not remembered
  }
  document.documentElement.lang = language;
  return i18n.changeLanguage(language);
}

export function currentLanguage(): Locale {
  return normalizeLanguage(i18n.language) ?? 'en';
}

void i18n.use(initReactI18next).init({
  resources: { en: { translation: en }, ru: { translation: ru } },
  lng: initialLanguage(),
  fallbackLng: 'en',
  interpolation: { escapeValue: false },
});
if (typeof document !== 'undefined') document.documentElement.lang = currentLanguage();

export default i18n;
