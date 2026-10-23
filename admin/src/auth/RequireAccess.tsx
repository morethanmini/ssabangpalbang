import type { ReactNode } from 'react';
import { Navigate } from 'react-router-dom';

import { FullPageSpinner } from '@/components/FullPageSpinner';
import { ForbiddenPage } from '@/pages/ForbiddenPage';

import { decideAccess } from './access';
import { useAuth } from './context';
import type { RouteAccess } from './types';

/**
 * 라우트 문지기 (앤테나 RequireAccess 패턴). 모든 화면이 routes.tsx 를 거쳐 이 컴포넌트로 감싸집니다.
 *
 * - 세션 확인 중(booting)에는 판단하지 않습니다 — 새로고침 직후 로그인 화면으로 잘못 튕기지 않게.
 * - 로그인 안 함 → 로그인 화면. 막힌 주소를 기억해 돌려보내지 않습니다(재로그인 후 첫 화면부터).
 * - 권한 없음 → 홈으로 몰래 보내지 않고 403 화면으로 이유를 알립니다.
 * 화면 숨김은 보조 UX 이며, 실제 차단은 서버가 모든 관리자 API 에서 다시 검사합니다(BE-071).
 */
export function RequireAccess({ access, children }: { access: RouteAccess; children: ReactNode }) {
  const { session, booting } = useAuth();

  if (access !== 'public' && booting) return <FullPageSpinner />;

  switch (decideAccess(access, session)) {
    case 'login':
      return <Navigate to="/login" replace />;
    case 'forbidden':
      return <ForbiddenPage />;
    case 'allow':
      return <>{children}</>;
  }
}
