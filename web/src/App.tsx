import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import type { ReactElement } from 'react';
import { useAuth } from './auth/AuthContext';
import { Layout } from './components/Layout';
import { LoginPage, RegisterPage } from './pages/AuthPages';
import { ProfilePage } from './pages/ProfilePage';
import { CatalogPage } from './pages/CatalogPage';
import { RecipePage } from './pages/RecipePage';
import { PlansPage } from './pages/PlansPage';
import { PlanPage } from './pages/PlanPage';
import { ShoppingPage } from './pages/ShoppingPage';
import { ShoppingListPage } from './pages/ShoppingListPage';
import { AdminMatchesPage } from './pages/AdminMatchesPage';
import { Loading } from './components/ui';

function RequireAuth({ children, admin }: { children: ReactElement; admin?: boolean }) {
  const { user, isAdmin } = useAuth();
  const location = useLocation();
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  if (admin && !isAdmin) return <Navigate to="/" replace />;
  return children;
}

export function App() {
  const { user, restoring } = useAuth();
  // Until the session is restored from the refresh cookie, private routes would redirect to sign-in.
  if (restoring) return <Loading />;
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<Navigate to={user ? '/plans' : '/recipes'} replace />} />
        <Route path="login" element={<LoginPage />} />
        <Route path="register" element={<RegisterPage />} />
        <Route path="recipes" element={<CatalogPage />} />
        <Route path="recipes/:id" element={<RecipePage />} />
        <Route path="profile" element={<RequireAuth><ProfilePage /></RequireAuth>} />
        <Route path="plans" element={<RequireAuth><PlansPage /></RequireAuth>} />
        <Route path="plans/:id" element={<RequireAuth><PlanPage /></RequireAuth>} />
        <Route path="shopping" element={<RequireAuth><ShoppingPage /></RequireAuth>} />
        <Route path="shopping/:id" element={<RequireAuth><ShoppingListPage /></RequireAuth>} />
        <Route path="admin/matches" element={<RequireAuth admin><AdminMatchesPage /></RequireAuth>} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
  );
}
