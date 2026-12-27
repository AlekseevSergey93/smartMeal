import { connect, event } from '../publication/measurement';
import { useEffect, useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import { ErrorBox } from '../components/ui';

function AuthForm({ mode }: { mode: 'login' | 'register' }) {
  useEffect(() => { if (mode === 'register') void connect(false); }, [mode]);
  const { t } = useTranslation();
  const { login, register, sessionExpired } = useAuth();
  const navigate = useNavigate();
  const from = (useLocation().state as { from?: string } | null)?.from;
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(undefined);
    try {
      if (mode === 'login') await login(email, password);
      else {
        await register(email, password);
        event('sign_up');
      }
      // A new user starts with the profile: the daily target and the menu depend on it.
      navigate(mode === 'register' ? '/profile' : from ?? '/plans', { replace: true });
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  const duplicate = error instanceof ApiError && error.status === 409 && mode === 'register';
  return (
    <form className="card narrow" onSubmit={submit}>
      <h1>{t(mode === 'login' ? 'auth.loginTitle' : 'auth.registerTitle')}</h1>
      {sessionExpired && mode === 'login' && <p className="warning">{t('errors.sessionExpired')}</p>}
      <label>
        {t('auth.email')}
        <input type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
      </label>
      <label>
        {t('auth.password')}
        <input
          type="password"
          autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
          required
          minLength={mode === 'register' ? 8 : undefined}
          maxLength={100}
          value={password}
          onChange={(e) => setPassword(e.target.value)}
        />
        {mode === 'register' && <small className="muted">{t('auth.passwordHint')}</small>}
      </label>
      {duplicate ? <p className="error">{t('auth.alreadyExists')}</p> : <ErrorBox error={error} />}
      <button type="submit" className="primary" disabled={busy}>
        {t(mode === 'login' ? 'auth.submitLogin' : 'auth.submitRegister')}
      </button>
      <p className="muted">
        {mode === 'login' ? (
          <>{t('auth.noAccount')} <Link to="/register">{t('nav.register')}</Link></>
        ) : (
          <>{t('auth.haveAccount')} <Link to="/login">{t('nav.login')}</Link></>
        )}
      </p>
    </form>
  );
}

export const LoginPage = () => <AuthForm mode="login" />;
export const RegisterPage = () => <AuthForm mode="register" />;
