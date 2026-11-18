import { request } from './client';
import type { ReprocessSummary } from './transactionGaps';

/**
 * 결손 제외 규칙 API(S15P31F104-207, 화면 225).
 * 제외된 범위는 이후 수집·재처리에서도 저장·결손 없이 건수만 셉니다. 해제(DELETE)는 본문이 없어 사유를 저장하지 않습니다.
 */
export type ExclusionScope = 'TRANSACTION' | 'COMPLEX';

/** 범위별로 필요한 키만 보냅니다(다른 범위 키를 넣으면 400) */
export type ExclusionCreateRequest =
  | { scope: 'TRANSACTION'; gapId: number; reason: string }
  | {
      scope: 'COMPLEX';
      aptSeq: string;
      aptDong: string /* '' = 단지 전체(명시) */;
      reason: string;
    };

export interface ExclusionCreateResult {
  exclusionId: number;
  /** 같은 범위 규칙이 이미 있으면 false(ignoredGaps 0, 사유는 처음 값) */
  created: boolean;
  ignoredGaps: number;
}

export interface ExclusionItem {
  id: number;
  scope: ExclusionScope;
  /** TRANSACTION 만 */
  gapKey: string | null;
  /** COMPLEX 만, aptDong '' = 단지 전체 */
  aptSeq: string | null;
  aptDong: string | null;
  reason: string;
  /** "ADMIN:9" */
  createdBy: string;
  createdAt: string;
  deletedAt: string | null;
  deletedBy: string | null;
  /** 지금 이 규칙으로 제외된 결손 수 */
  ignoredGaps: number;
}

export interface ExclusionDeleteResult {
  exclusionId: number;
  status: 'DELETED' | 'ALREADY_DELETED';
  reopenedGaps: number;
  recreatedFromSource: number;
  reprocess: ReprocessSummary;
}

const BASE = '/apartment/exclusions';

export const createExclusion = (body: ExclusionCreateRequest) =>
  request<ExclusionCreateResult>(BASE, { method: 'POST', body });

/** 최근 생성순, 페이지 없음 */
export const getExclusions = (params: { includeDeleted?: boolean } = {}) =>
  request<ExclusionItem[]>(BASE, { query: { includeDeleted: params.includeDeleted ?? false } });

export const deleteExclusion = (exclusionId: number) =>
  request<ExclusionDeleteResult>(`${BASE}/${exclusionId}`, { method: 'DELETE' });

export const exclusionKeys = {
  all: ['admin', 'apartment', 'exclusions'] as const,
  list: (includeDeleted: boolean) =>
    ['admin', 'apartment', 'exclusions', 'list', { includeDeleted }] as const,
};
