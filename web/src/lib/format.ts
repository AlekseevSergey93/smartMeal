import type { TFunction } from 'i18next';
import i18n from '../i18n';

const locale = () => (i18n.language === 'ru' ? 'ru-RU' : 'en-GB');

export function formatEur(value: number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  return new Intl.NumberFormat(locale(), { style: 'currency', currency: 'EUR' }).format(value);
}

export function formatNumber(value: number | null | undefined, maxFractionDigits = 0): string {
  if (value === null || value === undefined) return '—';
  return new Intl.NumberFormat(locale(), { maximumFractionDigits: maxFractionDigits }).format(value);
}

export function formatDate(iso: string | null | undefined): string {
  if (!iso) return '—';
  // LocalDate "2026-12-15" is parsed as local midnight, not UTC, to keep the day.
  const date = /^\d{4}-\d{2}-\d{2}$/.test(iso) ? new Date(`${iso}T00:00:00`) : new Date(iso);
  return new Intl.DateTimeFormat(locale(), { day: 'numeric', month: 'short', weekday: 'short' }).format(date);
}

export function today(): string {
  const d = new Date();
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

const MEASURE_UNITS = [
  'G', 'KG', 'MG', 'OZ', 'LB', 'ML', 'L', 'TSP', 'TBSP', 'CUP', 'GLASS', 'FL_OZ',
  'PIECE', 'CLOVE', 'SLICE', 'HEAD', 'BUNCH', 'SPRIG', 'PINCH', 'CAN', 'PACKAGE', 'STALK',
] as const;
type MeasureUnit = (typeof MEASURE_UNITS)[number];

/** Recipe unit code (catalog MeasureUnit) → localized abbreviation; an unknown code is shown as is. */
export function unitLabel(t: TFunction, unit: string): string {
  return MEASURE_UNITS.includes(unit as MeasureUnit) ? t(`enums.measure.${unit as MeasureUnit}`) : unit.toLowerCase();
}
