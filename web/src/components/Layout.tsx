import { NavLink, Outlet } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAuth } from '../auth/AuthContext';
import { LANGUAGES, currentLanguage } from '../i18n';
import type { Locale } from '../api/types';

export function Layout() {
  const { t } = useTranslation();
  const { user, isAdmin, logout, changeLanguage } = useAuth();

  return (
    <>
      <header className="topbar">
        <NavLink to="/" className="brand">{t('app.name')}</NavLink>
        <nav>
          <NavLink to="/recipes">{t('nav.catalog')}</NavLink>
          {user && (
            <>
              <NavLink to="/plans">{t('nav.plans')}</NavLink>
              <NavLink to="/shopping">{t('nav.shopping')}</NavLink>
              <NavLink to="/profile">{t('nav.profile')}</NavLink>
              {isAdmin && <NavLink to="/admin/matches">{t('nav.admin')}</NavLink>}
            </>
          )}
        </nav>
        <div className="topbar-end">
          <select
            aria-label={t('common.language')}
            value={currentLanguage()}
            onChange={(e) => void changeLanguage(e.target.value as Locale)}
          >
            {LANGUAGES.map((l) => <option key={l} value={l}>{l.toUpperCase()}</option>)}
          </select>
          {user ? (
            <button type="button" className="link" onClick={() => void logout()} title={user.email}>{t('nav.logout')}</button>
          ) : (
            <NavLink to="/login">{t('nav.login')}</NavLink>
          )}
        </div>
      </header>
      <main>
        <Outlet />
      </main>
    </>
  );
}
