import type { AdminSession, RouteAccess } from './types';

/** 라우트 접근 판단. 문지기(RequireAccess)와 메뉴 노출이 같은 기준을 쓰도록 한곳에 둡니다. */
export type AccessDecision = 'allow' | 'login' | 'forbidden';

export function decideAccess(access: RouteAccess, session: AdminSession | null): AccessDecision {
  if (access === 'public') return 'allow';
  if (!session) return 'login';
  if (access === 'authenticated') return 'allow';
  return session.permissions.includes(access) ? 'allow' : 'forbidden';
}

export function canAccess(access: RouteAccess, session: AdminSession | null): boolean {
  return decideAccess(access, session) === 'allow';
}
