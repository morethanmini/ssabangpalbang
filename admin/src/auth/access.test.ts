import { describe, expect, it } from 'vitest';

import { buildVisibleMenu, findActiveMenuPath } from '@/menu';

import { canAccess, decideAccess } from './access';
import type { AdminSession } from './types';

const fullAdmin: AdminSession = {
  adminId: 1,
  name: '전체',
  permissions: ['COMMUNITY', 'BM', 'APARTMENT', 'REVIEW', 'AI_OPS'],
};
const communityOnly: AdminSession = { adminId: 2, name: '커뮤니티', permissions: ['COMMUNITY'] };

describe('decideAccess', () => {
  it('public 은 로그인 없이도 열린다', () => {
    expect(decideAccess('public', null)).toBe('allow');
  });

  it('로그인이 필요한 화면은 세션이 없으면 로그인으로 보낸다', () => {
    expect(decideAccess('authenticated', null)).toBe('login');
    expect(decideAccess('BM', null)).toBe('login');
  });

  it('권한이 있으면 열리고, 없으면 403 이다', () => {
    expect(decideAccess('COMMUNITY', communityOnly)).toBe('allow');
    expect(decideAccess('BM', communityOnly)).toBe('forbidden');
    expect(decideAccess('authenticated', communityOnly)).toBe('allow');
  });
});

const groups = [
  { key: 'community', label: '커뮤니티', permission: 'COMMUNITY' as const },
  { key: 'bm', label: '수익 모델', permission: 'BM' as const },
];
const routes = [
  { path: '/', title: '홈', access: 'authenticated' as const },
  { path: '/community/reports', title: '신고함', access: 'COMMUNITY' as const, menu: 'community' },
  { path: '/bm/ads', title: '분양 광고', access: 'BM' as const, menu: 'bm' },
];

describe('buildVisibleMenu', () => {
  it('권한 있는 메뉴 묶음만 보인다', () => {
    const menu = buildVisibleMenu(groups, routes, communityOnly);
    expect(menu.map((entry) => entry.group.key)).toEqual(['community']);
    expect(menu[0].items.map((route) => route.path)).toEqual(['/community/reports']);
  });

  it('메뉴에 보이는 화면은 모두 문지기를 통과한다', () => {
    for (const session of [fullAdmin, communityOnly]) {
      for (const { items } of buildVisibleMenu(groups, routes, session)) {
        for (const route of items) expect(canAccess(route.access, session)).toBe(true);
      }
    }
  });

  it('로그인 전에는 메뉴가 없다', () => {
    expect(buildVisibleMenu(groups, routes, null)).toEqual([]);
  });
});

describe('findActiveMenuPath', () => {
  it('상세 주소에서도 부모 메뉴를 켠다', () => {
    expect(findActiveMenuPath('/bm/ads/12', routes)).toBe('/bm/ads');
    expect(findActiveMenuPath('/bm/ads', routes)).toBe('/bm/ads');
  });

  it('비슷한 접두어는 같은 메뉴로 보지 않는다', () => {
    expect(findActiveMenuPath('/bm/adsx', routes)).toBeUndefined();
  });
});
