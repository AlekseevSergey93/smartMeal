// Thin fetch wrapper: the access token in the Authorization header, the UI language in Accept-Language,
// errors (Spring ProblemDetail or the default /error body) turned into ApiError.
// The access token is short-lived and kept in memory; it is renewed with the refresh token, an HttpOnly cookie
// the browser sends to /api/v1/auth only (ADR-8). Scripts never see the refresh token.

export class ApiError extends Error {
  readonly status: number;
  readonly detail: string | null;

  constructor(status: number, detail: string | null) {
    super(detail ?? `HTTP ${status}`);
    this.name = 'ApiError';
    this.status = status;
    this.detail = detail;
  }
}

export interface ClientContext {
  getToken(): string | null;
  /** A new access token after sign-in or refresh; null when the session is over. */
  setToken(token: string | null): void;
  getLanguage(): string;
  /** The session could not be renewed (refresh token expired or revoked): the user has to sign in again. */
  onSessionEnded(): void;
}

let context: ClientContext = {
  getToken: () => null,
  setToken: () => {},
  getLanguage: () => 'en',
  onSessionEnded: () => {},
};

export function configureClient(next: ClientContext): void {
  context = next;
}

type Query = Record<string, string | number | boolean | string[] | undefined | null>;

const BASE = '/api/v1';
const AUTH = '/auth/';

export function buildQuery(query?: Query): string {
  if (!query) return '';
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value === undefined || value === null || value === '') continue;
    if (Array.isArray(value)) value.forEach((v) => params.append(key, v));
    else params.append(key, String(value));
  }
  const s = params.toString();
  return s ? `?${s}` : '';
}

let refreshing: Promise<string | null> | null = null;

/**
 * Exchanges the refresh cookie for a new access token. Single flight: parallel 401s (and React StrictMode's
 * double effects) share one request, because a refresh token is single use (rotation).
 */
export function refreshSession(): Promise<string | null> {
  refreshing ??= (async () => {
    try {
      const response = await fetch(`${BASE}/auth/refresh`, { method: 'POST', credentials: 'same-origin' });
      const token = response.ok ? ((await response.json()).accessToken as string) : null;
      context.setToken(token);
      return token;
    } catch {
      return null; // network error: keep the current state, the next request will try again
    } finally {
      refreshing = null;
    }
  })();
  return refreshing;
}

export async function request<T>(method: string, path: string, body?: unknown, query?: Query): Promise<T> {
  const response = await send(method, path, body, query, context.getToken());
  return parse<T>(response);
}

async function send(method: string, path: string, body: unknown, query: Query | undefined,
                    token: string | null, retried = false): Promise<Response> {
  // Auth endpoints never get the access token: an expired one would be rejected before reaching them.
  const authEndpoint = path.startsWith(AUTH);
  const headers: Record<string, string> = {
    Accept: 'application/json',
    'Accept-Language': context.getLanguage(),
  };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token && !authEndpoint) headers.Authorization = `Bearer ${token}`;

  const response = await fetch(`${BASE}${path}${buildQuery(query)}`, {
    method,
    headers,
    credentials: 'same-origin',
    body: body === undefined ? undefined : JSON.stringify(body),
  });

  // The access token expired: renew it once and repeat the request.
  if (response.status === 401 && token && !authEndpoint && !retried) {
    const renewed = await refreshSession();
    if (renewed) return send(method, path, body, query, renewed, true);
    context.onSessionEnded();
  }
  return response;
}

async function parse<T>(response: Response): Promise<T> {
  if (!response.ok) throw new ApiError(response.status, await readDetail(response));
  if (response.status === 204) return undefined as T;
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

async function readDetail(response: Response): Promise<string | null> {
  try {
    const body = await response.json();
    return body?.detail ?? body?.message ?? body?.error ?? null;
  } catch {
    return null;
  }
}
