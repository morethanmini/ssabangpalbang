/**
 * 관리자 권한(메뉴 묶음 단위). 서버(BE-071)가 관리자 세션마다 내려주는 값과 같아야 합니다.
 * 화면 숨김은 보조 UX 이고, 실제 차단은 서버가 모든 관리자 API 에서 다시 검사합니다.
 */
export const ADMIN_PERMISSIONS = ['COMMUNITY', 'BM', 'APARTMENT', 'REVIEW', 'AI_OPS'] as const;

export type AdminPermission = (typeof ADMIN_PERMISSIONS)[number];

/** 라우트 접근 조건: 누구나 / 로그인한 관리자 누구나 / 특정 권한 보유자 */
export type RouteAccess = 'public' | 'authenticated' | AdminPermission;

export interface AdminSession {
  adminId: number;
  name: string;
  permissions: AdminPermission[];
}
