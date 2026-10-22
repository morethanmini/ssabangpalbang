import { ADMIN_PERMISSIONS, type AdminSession } from '@/auth/types';

import type { AuthApi } from './auth';
import { ApiError } from './client';

/**
 * BE-071 이 나오기 전 화면 개발용 가짜 로그인 (VITE_ADMIN_AUTH_MODE=mock, 개발 서버 전용).
 * 실제 비밀번호를 검사하지 않으며, 세션은 이 탭의 sessionStorage 에만 둡니다.
 *
 * - admin  : 모든 메뉴 권한
 * - viewer : 커뮤니티 메뉴만 (권한 없음 화면 확인용)
 */
const STORAGE_KEY = 'ssbp-admin-mock-session';

const MOCK_ACCOUNTS: Record<string, AdminSession> = {
  admin: { adminId: 1, name: '개발용 관리자', permissions: [...ADMIN_PERMISSIONS] },
  viewer: { adminId: 2, name: '개발용 조회 관리자', permissions: ['COMMUNITY'] },
};

const delay = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

export const mockAuthApi: AuthApi = {
  async login({ loginId }) {
    await delay(300);
    const session = MOCK_ACCOUNTS[loginId.trim()];
    if (!session) {
      throw new ApiError(401, 'MOCK_LOGIN_FAILED', '가짜 로그인 계정은 admin 또는 viewer 예요.');
    }
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(session));
    return session;
  },
  async me() {
    await delay(200);
    const saved = sessionStorage.getItem(STORAGE_KEY);
    return saved ? (JSON.parse(saved) as AdminSession) : null;
  },
  async logout() {
    sessionStorage.removeItem(STORAGE_KEY);
  },
};
