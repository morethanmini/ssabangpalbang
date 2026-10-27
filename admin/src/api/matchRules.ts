import { request } from './client';

/**
 * 수동 매칭 규칙 API(S15P31F104-207). 227(검수·재연결)은 목록 조회만 씁니다.
 * 225(미매칭)가 이 파일에 미리보기·적용·삭제 함수를 더하고 같은 쿼리 키를 씁니다.
 */
export interface MatchRuleItem {
  id: number;
  aptSeq: string;
  /** '' = 단지 전체 */
  aptDong: string;
  apartmentId: number;
  apartmentName: string | null;
  /** admin_account.id(운영 SQL 로 넣은 규칙은 null) */
  createdBy: number | null;
  createdAt: string;
  updatedAt: string;
  /** 살아 있는 규칙은 null */
  deletedAt: string | null;
}

/** 최근 생성순 */
export const getMatchRules = (params: { aptSeq?: string; includeDeleted?: boolean } = {}) =>
  request<MatchRuleItem[]>('/apartment/match-rules', {
    query: { aptSeq: params.aptSeq, includeDeleted: params.includeDeleted ?? false },
  });

export const matchRuleKeys = {
  all: ['admin', 'apartment', 'match-rules'] as const,
  list: (aptSeq: string | null, includeDeleted = false) =>
    ['admin', 'apartment', 'match-rules', 'list', { aptSeq, includeDeleted }] as const,
};
