import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { configureClient, refreshSession } from '../api/client';
import { authApi, meApi } from '../api/endpoints';
import type { Locale, UserResponse } from '../api/types';
import { currentLanguage, normalizeLanguage, setLanguage } from '../i18n';
import { rolesOf } from './jwt';

interface AuthState {
  user: UserResponse | null;
  isAdmin: boolean;
  /** The session is being restored from the refresh cookie: private pages wait instead of redirecting. */
  restoring: boolean;
  /** Set when the session ended (refresh token expired or revoked): the login page explains why. */
  sessionExpired: boolean;
  login(email: string, password: string): Promise<void>;
  register(email: string, password: string): Promise<void>;
  logout(): Promise<void>;
  changeLanguage(language: Locale): Promise<void>;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  // The short-lived access token lives only in memory (ADR-8); the refresh token is an HttpOnly cookie.
  const tokenRef = useRef<string | null>(null);
  const [user, setUser] = useState<UserResponse | null>(null);
  const [isAdmin, setAdmin] = useState(false);
  const [restoring, setRestoring] = useState(true);
  const [sessionExpired, setSessionExpired] = useState(false);

  // Configured during the first render, not in an effect: children effects run before the parent's,
  // and their first requests must already carry the language (and later the token).
  useState(() =>
    configureClient({
      getToken: () => tokenRef.current,
      setToken: (token) => {
        tokenRef.current = token;
        // roles are computed by the server on every refresh: a change of the admin list applies without sign-in
        setAdmin(token ? rolesOf(token).includes('ADMIN') : false);
      },
      getLanguage: currentLanguage,
      onSessionEnded: () => {
        tokenRef.current = null;
        setSessionExpired(true);
        setUser(null);
        setAdmin(false);
      },
    }),
  );

  /** The account language wins over the one remembered by the browser. */
  const loadUser = useCallback(async () => {
    const me = await meApi.get();
    const language = normalizeLanguage(me.locale);
    if (language && language !== currentLanguage()) await setLanguage(language);
    setSessionExpired(false);
    setUser(me);
  }, []);

  // A page reload keeps the session: the refresh cookie gives a new access token.
  useEffect(() => {
    let active = true;
    refreshSession()
      .then((token) => (token && active ? loadUser() : undefined))
      .catch(() => undefined) // not signed in: a guest
      .finally(() => active && setRestoring(false));
    return () => {
      active = false;
    };
  }, [loadUser]);

  const login = useCallback(async (email: string, password: string) => {
    const token = await authApi.login(email, password);
    tokenRef.current = token.accessToken;
    setAdmin(rolesOf(token.accessToken).includes('ADMIN'));
    try {
      await loadUser();
    } catch (e) {
      tokenRef.current = null;
      throw e;
    }
  }, [loadUser]);

  const register = useCallback(async (email: string, password: string) => {
    await authApi.register(email, password, currentLanguage());
    await login(email, password);
  }, [login]);

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } catch {
      // the server is unreachable: the cookie stays until it expires, the local session ends anyway
    }
    tokenRef.current = null;
    setUser(null);
    setAdmin(false);
  }, []);

  const changeLanguage = useCallback(async (language: Locale) => {
    await setLanguage(language);
    // The account language is remembered on the server; the UI switches even if saving fails.
    if (tokenRef.current) {
      try {
        setUser(await meApi.changeLocale(language));
      } catch {
        // ignored: the next sign-in falls back to the previous account language
      }
    }
  }, []);

  const value = useMemo(
    () => ({ user, isAdmin, restoring, sessionExpired, login, register, logout, changeLanguage }),
    [user, isAdmin, restoring, sessionExpired, login, register, logout, changeLanguage],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth outside AuthProvider');
  return ctx;
}
