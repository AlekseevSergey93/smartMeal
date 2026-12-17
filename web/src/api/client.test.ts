import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, buildQuery, configureClient, request, type ClientContext } from './client';
import { mockFetch } from '../test/http';

let token: string | null;
let context: ClientContext;

beforeEach(() => {
  token = 'jwt';
  context = {
    getToken: () => token,
    setToken: vi.fn((next: string | null) => { token = next; }),
    getLanguage: () => 'ru',
    onSessionEnded: vi.fn(),
  };
  configureClient(context);
});
afterEach(() => vi.unstubAllGlobals());

describe('buildQuery', () => {
  it('repeats array values and skips empty ones', () => {
    expect(buildQuery({ q: 'soup', tag: ['VEGAN', 'QUICK'], cuisine: undefined, maxCookTime: null, page: 0 }))
      .toBe('?q=soup&tag=VEGAN&tag=QUICK&page=0');
    expect(buildQuery({ q: '' })).toBe('');
  });
});

describe('request', () => {
  it('sends the token and the UI language', async () => {
    const calls = mockFetch({ 'GET /api/v1/me': { id: '1' } });

    await expect(request('GET', '/me')).resolves.toEqual({ id: '1' });
    expect(calls[0].headers).toMatchObject({ Authorization: 'Bearer jwt', 'Accept-Language': 'ru' });
  });

  it('turns a ProblemDetail into ApiError', async () => {
    mockFetch({ 'POST /api/v1/users': () => ({ status: 409, body: { status: 409, detail: 'User exists' } }) });

    const error = await request('POST', '/users', {}).catch((e) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 409, detail: 'User exists' });
  });

  it('renews an expired access token with the refresh cookie and repeats the request', async () => {
    const calls = mockFetch({
      'GET /api/v1/me': (call) => call.headers.Authorization === 'Bearer fresh'
        ? { body: { id: '1' } } : { status: 401 },
      'POST /api/v1/auth/refresh': { accessToken: 'fresh' },
    });

    await expect(request('GET', '/me')).resolves.toEqual({ id: '1' });
    expect(calls.map((c) => c.url)).toEqual(['/api/v1/me', '/api/v1/auth/refresh', '/api/v1/me']);
    expect(context.setToken).toHaveBeenCalledWith('fresh');
    expect(context.onSessionEnded).not.toHaveBeenCalled();
  });

  it('ends the session when the refresh token is no longer valid', async () => {
    mockFetch({
      'GET /api/v1/me': () => ({ status: 401 }),
      'POST /api/v1/auth/refresh': () => ({ status: 401 }),
    });

    await expect(request('GET', '/me')).rejects.toMatchObject({ status: 401 });
    expect(context.onSessionEnded).toHaveBeenCalledTimes(1);
    expect(token).toBeNull();
  });

  it('shares one refresh between parallel requests (the refresh token is single use)', async () => {
    const calls = mockFetch({
      'GET /api/v1/me': (call) => call.headers.Authorization === 'Bearer fresh' ? { body: {} } : { status: 401 },
      'GET /api/v1/meal-plans': (call) => call.headers.Authorization === 'Bearer fresh' ? { body: [] } : { status: 401 },
      'POST /api/v1/auth/refresh': { accessToken: 'fresh' },
    });

    await Promise.all([request('GET', '/me'), request('GET', '/meal-plans')]);
    expect(calls.filter((c) => c.url === '/api/v1/auth/refresh')).toHaveLength(1);
  });

  it('never sends the access token to auth endpoints and does not refresh on a wrong password', async () => {
    const calls = mockFetch({ 'POST /api/v1/auth/login': () => ({ status: 401, body: { detail: 'Invalid' } }) });

    await expect(request('POST', '/auth/login', {})).rejects.toMatchObject({ status: 401 });
    expect(calls).toHaveLength(1);
    expect(calls[0].headers.Authorization).toBeUndefined();
    expect(context.onSessionEnded).not.toHaveBeenCalled();
  });

  it('accepts 204 without a body', async () => {
    mockFetch({ 'DELETE /api/v1/me/daily-target/override': () => ({ status: 204 }) });
    await expect(request('DELETE', '/me/daily-target/override')).resolves.toBeUndefined();
  });
});
