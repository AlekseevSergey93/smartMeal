import { describe, expect, it } from 'vitest';
import en from './en';
import ru from './ru';
import { normalizeLanguage } from '.';

function keys(value: object, prefix = ''): string[] {
  return Object.entries(value).flatMap(([k, v]) =>
    typeof v === 'object' ? keys(v, `${prefix}${k}.`) : [`${prefix}${k}`]);
}

describe('i18n', () => {
  it('has the same keys in RU and EN', () => {
    expect(keys(ru).sort()).toEqual(keys(en).sort());
  });

  it('normalizes browser and account languages', () => {
    expect(normalizeLanguage('ru-RU')).toBe('ru');
    expect(normalizeLanguage('EN')).toBe('en');
    expect(normalizeLanguage('el')).toBeNull();
    expect(normalizeLanguage(null)).toBeNull();
  });
});
