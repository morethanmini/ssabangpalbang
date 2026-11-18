import { useQueryClient } from '@tanstack/react-query';
import { App as AntApp } from 'antd';
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

import { authApi, type LoginRequest } from '@/api/auth';
import { setUnauthorizedHandler } from '@/api/client';

import { AuthContext, type AuthContextValue } from './context';
import type { AdminSession } from './types';

/**
 * 관리자 세션 상태를 한곳에서 관리합니다 (앤테나 AuthContext 패턴).
 *
 * - booting: 새로고침·주소 직접 입력 직후 서버에 "나 누구?"를 묻는 중. 이때는 문지기가 판단하지 않습니다.
 * - 로그아웃·세션 만료: 서버 세션을 끊고 화면에 남은 조회 캐시를 전부 비운 뒤 로그인으로 보냅니다.
 *   (뒤로가기·다른 관리자 재로그인 때 이전 데이터가 남지 않게 — FE-035 인수 조건)
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<AdminSession | null>(null);
  const [booting, setBooting] = useState(true);
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const { message } = AntApp.useApp();
  const expiredNoticeShown = useRef(false);

  const resetLocalState = useCallback(() => {
    setSession(null);
    queryClient.cancelQueries();
    queryClient.clear();
  }, [queryClient]);

  useEffect(() => {
    let active = true;
    authApi
      .me()
      .then((me) => {
        if (active) setSession(me);
      })
      .catch(() => {
        if (active) setSession(null);
      })
      .finally(() => {
        if (active) setBooting(false);
      });
    return () => {
      active = false;
    };
  }, []);

  // 어떤 관리자 API 든 401 을 받으면 여기로 옵니다. 여러 요청이 동시에 401 이어도 안내는 한 번만.
  useEffect(() => {
    setUnauthorizedHandler(() => {
      resetLocalState();
      if (!expiredNoticeShown.current) {
        expiredNoticeShown.current = true;
        message.warning('로그인 세션이 만료됐어요. 다시 로그인해 주세요.');
      }
      navigate('/login', { replace: true });
    });
    return () => setUnauthorizedHandler(null);
  }, [message, navigate, resetLocalState]);

  // 로그아웃 뒤 브라우저 뒤로가기로 캐시된 페이지(bfcache)가 그대로 보이지 않게 다시 불러옵니다.
  useEffect(() => {
    const onPageShow = (event: PageTransitionEvent) => {
      if (event.persisted) window.location.reload();
    };
    window.addEventListener('pageshow', onPageShow);
    return () => window.removeEventListener('pageshow', onPageShow);
  }, []);

  const login = useCallback(
    async (body: LoginRequest) => {
      resetLocalState();
      const me = await authApi.login(body);
      expiredNoticeShown.current = false;
      setSession(me);
      return me;
    },
    [resetLocalState],
  );

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } finally {
      resetLocalState();
      navigate('/login', { replace: true });
    }
  }, [navigate, resetLocalState]);

  const value = useMemo<AuthContextValue>(
    () => ({ session, booting, login, logout }),
    [session, booting, login, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
