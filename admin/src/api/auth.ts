import type { AdminSession } from '@/auth/types';

import { request, SessionExpiredError } from './client';
import { mockAuthApi } from './mockAuth';

/**
 * 관리자 인증 API. 계약은 BE-071(관리자 웹 전용 로그인·세션)과 맞춥니다 — 확정 전 가정:
 *   POST /api/v1/admin/auth/login  { loginId, password } → 세션 쿠키 발급 + AdminSession
 *   GET  /api/v1/admin/auth/me     → AdminSession (세션 없으면 401)
 *   POST /api/v1/admin/auth/logout → 세션 폐기
 */
export interface LoginRequest {
  loginId: string;
  password: string;
}

export interface AuthApi {
  login(body: LoginRequest): Promise<AdminSession>;
  me(): Promise<AdminSession | null>;
  logout(): Promise<void>;
}

const serverAuthApi: AuthApi = {
  login: (body) =>
    request<AdminSession>('/auth/login', { method: 'POST', body, skipUnauthorizedHandler: true }),
  me: async () => {
    try {
      return await request<AdminSession>('/auth/me', { skipUnauthorizedHandler: true });
    } catch (error) {
      if (error instanceof SessionExpiredError) return null;
      throw error;
    }
  },
  logout: () => request<void>('/auth/logout', { method: 'POST', skipUnauthorizedHandler: true }),
};

/** 가짜 로그인은 개발 서버에서만 켤 수 있습니다. 운영 빌드에는 절대 들어가지 않게 DEV 로 한 번 더 막습니다. */
export const isMockAuth = import.meta.env.DEV && import.meta.env.VITE_ADMIN_AUTH_MODE === 'mock';

export const authApi: AuthApi = isMockAuth ? mockAuthApi : serverAuthApi;
