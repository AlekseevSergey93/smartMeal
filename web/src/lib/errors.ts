import type { TFunction } from 'i18next';
import { ApiError } from '../api/client';

const KNOWN = [400, 401, 403, 404, 409, 422] as const;
type Known = (typeof KNOWN)[number];

/** A localized message for an API error; server details are in English, so they are shown only as a hint. */
export function errorMessage(t: TFunction, error: unknown): { message: string; detail: string | null } {
  if (error instanceof ApiError) {
    const known = KNOWN.includes(error.status as Known);
    return {
      message: known ? t(`errors.http${error.status as Known}`) : t('errors.generic'),
      detail: error.detail,
    };
  }
  if (error instanceof TypeError) return { message: t('errors.network'), detail: null };
  return { message: t('errors.generic'), detail: null };
}
