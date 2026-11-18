import type { InfiniteData } from '@tanstack/react-query';

import type { CommunityPostList, CommunityPostListItem } from './types';

/**
 * 커뮤니티 목록 캐시 한 개. 목록 탭은 무한스크롤(useCommunityPostsInfinite)이라 `pages` 모양이고,
 * 같은 root 키 아래 단일 페이지 목록이 있을 수도 있어 두 모양을 모두 받는다.
 */
export type CommunityPostListCache =
  | InfiniteData<CommunityPostList, string | null>
  | CommunityPostList;

function patchPage(
  page: CommunityPostList,
  postId: number,
  patch: Partial<CommunityPostListItem>,
): CommunityPostList {
  if (!Array.isArray(page.content)) return page;
  return {
    ...page,
    content: page.content.map((post) => (post.postId === postId ? { ...post, ...patch } : post)),
  };
}

/**
 * 목록 캐시에서 글 하나의 숫자(좋아요·댓글·조회 등)만 바꾼다.
 * 모르는 모양이면 건드리지 않는다. 캐시 갱신이 실패해 이미 성공한 요청이 오류로 보이면 안 되기 때문이다.
 */
export function patchCommunityPostListCache(
  current: CommunityPostListCache | undefined,
  postId: number,
  patch: Partial<CommunityPostListItem>,
): CommunityPostListCache | undefined {
  if (current === undefined || current === null) return current;
  if ('pages' in current && Array.isArray(current.pages)) {
    return { ...current, pages: current.pages.map((page) => patchPage(page, postId, patch)) };
  }
  if ('content' in current) return patchPage(current, postId, patch);
  return current;
}
