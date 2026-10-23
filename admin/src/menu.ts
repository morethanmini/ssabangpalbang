import { canAccess } from '@/auth/access';
import type { AdminSession, AdminPermission, RouteAccess } from '@/auth/types';

/**
 * 왼쪽 메뉴를 라우트 표에서 만듭니다. 문지기와 같은 canAccess 기준을 써서
 * "메뉴에는 보이는데 들어가면 403" 같은 어긋남이 생기지 않게 합니다.
 * JSX 없이 순수 데이터만 다뤄 단위 테스트가 가능합니다.
 */
export interface MenuRouteLike {
  path: string;
  title: string;
  access: RouteAccess;
  menu?: string;
}

export interface MenuGroupLike {
  key: string;
  label: string;
  permission: AdminPermission;
}

export interface VisibleMenuGroup<G extends MenuGroupLike, R extends MenuRouteLike> {
  group: G;
  items: R[];
}

export function buildVisibleMenu<G extends MenuGroupLike, R extends MenuRouteLike>(
  groups: G[],
  routes: R[],
  session: AdminSession | null,
): VisibleMenuGroup<G, R>[] {
  return groups
    .filter((group) => canAccess(group.permission, session))
    .map((group) => ({
      group,
      items: routes.filter((route) => route.menu === group.key && canAccess(route.access, session)),
    }))
    .filter((entry) => entry.items.length > 0);
}

/** 현재 주소에 해당하는 메뉴 항목(가장 길게 일치하는 경로)을 찾습니다. 상세 화면에서도 부모 메뉴가 켜지게. */
export function findActiveMenuPath(pathname: string, routes: MenuRouteLike[]): string | undefined {
  return routes
    .filter((route) => route.menu)
    .map((route) => route.path)
    .filter((path) => pathname === path || pathname.startsWith(`${path}/`))
    .sort((a, b) => b.length - a.length)[0];
}
