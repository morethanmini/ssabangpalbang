import { request } from './client';
import type { ReprocessSummary } from './transactionGaps';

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

/* ---- 225(미매칭) 추가: 미리보기·적용·삭제 미리보기·삭제 ---- */

/** 미리보기·적용 본문(같은 입력). aptDong '' = 단지 전체(명시 선택일 때만) */
export interface MatchRuleRequest {
  aptSeq: string;
  aptDong: string;
  apartmentId: number;
}

export type MatchRuleBlockReason = 'EXISTING_TRANSACTIONS_AFFECTED' | 'NOTHING_TO_COVER';

export interface MatchRulePreview {
  pendingGapsCovered: number;
  pendingGapsNotCovered: number;
  existingTransactionsAffected: number;
  representable: boolean;
  blockReason: MatchRuleBlockReason | null;
  splitComplexWarning: boolean;
  candidateApartmentIds: number[];
  /** 같은 범위의 살아 있는 규칙. 다른 아파트면 적용이 409 MATCH_RULE_CONFLICT */
  activeRule: { ruleId: number; apartmentId: number } | null;
  ingestRunning: boolean;
}

export interface MatchRuleApplyResult {
  ruleId: number;
  /** 201 true, 같은 규칙이 이미 있으면 200 false(재처리만 다시) */
  created: boolean;
  reprocess: ReprocessSummary;
}

export interface MatchRuleDeletePreview {
  ruleId: number;
  deleted: boolean;
  attachedTransactions: number;
}

export interface MatchRuleDeleteResult {
  ruleId: number;
  status: 'DELETED' | 'ALREADY_DELETED';
  detachedTransactions: number;
}

export const previewMatchRule = (body: MatchRuleRequest) =>
  request<MatchRulePreview>('/apartment/match-rules/preview', { method: 'POST', body });

export const applyMatchRule = (body: MatchRuleRequest) =>
  request<MatchRuleApplyResult>('/apartment/match-rules', { method: 'POST', body });

export const previewMatchRuleDelete = (ruleId: number) =>
  request<MatchRuleDeletePreview>(`/apartment/match-rules/${ruleId}/delete-preview`, {
    method: 'POST',
  });

export const deleteMatchRule = (ruleId: number) =>
  request<MatchRuleDeleteResult>(`/apartment/match-rules/${ruleId}`, { method: 'DELETE' });
