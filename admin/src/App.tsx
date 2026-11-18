import { Route, Routes } from 'react-router-dom';

import { RequireAccess } from '@/auth/RequireAccess';
import { AdminLayout } from '@/layout/AdminLayout';
import { LoginPage } from '@/pages/LoginPage';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { ADMIN_ROUTES } from '@/routes';

/** 라우트 표의 모든 화면을 공통 레이아웃 안에 두고, 화면마다 문지기로 감쌉니다. */
export function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route
        element={
          <RequireAccess access="authenticated">
            <AdminLayout />
          </RequireAccess>
        }
      >
        {ADMIN_ROUTES.map((route) => (
          <Route
            key={route.path}
            path={route.path}
            element={<RequireAccess access={route.access}>{route.element}</RequireAccess>}
          />
        ))}
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  );
}
