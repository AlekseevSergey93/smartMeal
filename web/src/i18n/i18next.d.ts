import 'i18next';
import type { Resources } from './en';

// Typed keys: t('nav.unknown') fails the type check.
declare module 'i18next' {
  interface CustomTypeOptions {
    defaultNS: 'translation';
    resources: { translation: Resources };
  }
}
