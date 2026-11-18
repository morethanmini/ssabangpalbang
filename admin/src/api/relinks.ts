import type { RelinkChange, RelinkCounts } from './apartmentTransfer';
import type { PageResponse } from './apartments';
import { request } from './client';

/**
 * 관리자 저장 실거래 재연결 API(S15P31F104-226, 화면 227).
 * - 범위는 aptSeq(+동, 재판정이면 기간) 안의 **모든 저장 거래**이며 연결 아파트로 거르지 않습니다.
 * - 규칙 작업(RULE_*)에는 기간(fromYm·toYm) 키를 넣지 않습니다(D2).
 * - 실행·재시도는 HTTP 200 이어도 status 가 SUCCEEDED 가 아니면 미완료입니다(client 가 성공 code 를 버리므로 status 로 판정).
 * - 부분일치 전환(/relinks/name-partial-conversion)은 운영 절차라 화면에서 부르지 않습니다.
 * RelinkChange·RelinkCounts 는 224 이관 타입과 같은 모양이라 apartmentTransfer.ts 의 것을 그대로 씁니다.
 */
export type { RelinkChange, RelinkCounts };

export type RelinkTargetType = 'RULE_APPLY' | 'RULE_UPDATE' | 'RULE_RELEASE' | 'REMATCH';
export type RelinkOperationName = RelinkTargetType | 'NAME_PARTIAL_CONVERSION';
export type RelinkStatus = 'RUNNING' | 'SUCCEEDED' | 'PARTIAL' | 'FAILED';
export type RelinkItemResult = 'RELINKED' | 'DETACHED' | 'UNCHANGED' | 'SKIPPED_NO_SOURCE';

export const RELINK_TARGET_TYPES: readonly RelinkTargetType[] = [
  'RULE_APPLY',
  'RULE_UPDATE',
  'RULE_RELEASE',
  'REMATCH',
];
export const RELINK_STATUSES: readonly RelinkStatus[] = [
  'RUNNING',
  'SUCCEEDED',
  'PARTIAL',
  'FAILED',
];

export type RelinkTarget =
  | { type: 'RULE_APPLY'; apartmentId: number }
  | { type: 'RULE_UPDATE'; ruleId: number; apartmentId: number }
  | { type: 'RULE_RELEASE'; ruleId: number }
  | { type: 'REMATCH' };

export interface RelinkRequest {
  /** 1~20자(trim) */
  aptSeq: string;
  /** '' = 단지 전체, ≤30자 */
  aptDong: string;
  /** REMATCH 에만 키가 있을 수 있음(D2), YYYYMM */
  fromYm?: string;
  toYm?: string;
  target: RelinkTarget;
  /** 1~500자(trim) */
  reason: string;
}

export interface RelinkPreview {
  operation: RelinkTargetType;
  aptSeq: string;
  aptDong: string;
  fromYm: string | null;
  toYm: string | null;
  targetTransactions: number;
  changes: RelinkChange[];
  unchangedCount: number;
  detachCount: number;
  detachReasons: Record<string, number>;
  pendingRecoverable: number;
  skippedNoSource: number;
  ruleDetachCount: number;
  ruleId: number | null;
  ingestRunning: boolean;
}

export interface RelinkResult {
  historyId: number;
  operation: RelinkOperationName;
  status: RelinkStatus;
  counts: RelinkCounts;
  ruleId: number | null;
}

export interface RelinkHistoryItem {
  historyId: number;
  operation: RelinkOperationName;
  /** 전환 이력은 null */
  aptSeq: string | null;
  aptDong: string | null;
  scope: {
    aptSeq?: string;
    aptDong?: string;
    fromYm?: string | null;
    toYm?: string | null;
    matchMethod?: string;
  };
  target: { type: string; apartmentId?: number; ruleId?: number };
  reason: string;
  status: RelinkStatus;
  /** 빈 건수는 0·null 로 옴 */
  counts: RelinkCounts;
  ruleId: number | null;
  ruleChanged: boolean;
  transactionsDone: boolean;
  recoveryDone: boolean;
  attemptCount: number;
  requestedBy: string;
  startedAt: string;
  finishedAt: string | null;
  /** 예외 종류·SQLState·오류 code 만 */
  lastError: string | null;
}

export interface RelinkItem {
  itemId: number;
  transactionId: number | null;
  dedupKey: string;
  beforeApartmentId: number | null;
  afterApartmentId: number | null;
  beforeMatchMethod: string | null;
  afterMatchMethod: string | null;
  result: RelinkItemResult;
  gapReasonCode: string | null;
  createdAt: string;
}

export interface RelinkHistoryParams {
  aptSeq?: string;
  status?: RelinkStatus;
  page?: number;
  size?: number;
}

const BASE = '/apartment/relinks';

export const previewRelink = (body: RelinkRequest) =>
  request<RelinkPreview>(`${BASE}/preview`, { method: 'POST', body });

export const executeRelink = (body: RelinkRequest) =>
  request<RelinkResult>(BASE, { method: 'POST', body });

/** 본문 없음. 응답 counts 는 누적 */
export const retryRelink = (historyId: number) =>
  request<RelinkResult>(`${BASE}/${historyId}/retry`, { method: 'POST' });

/** 최근순 */
export const getRelinkHistories = (params: RelinkHistoryParams = {}) =>
  request<PageResponse<RelinkHistoryItem>>(BASE, {
    query: {
      aptSeq: params.aptSeq,
      status: params.status,
      page: params.page ?? 0,
      size: params.size ?? 20,
    },
  });

export const getRelinkHistory = (historyId: number) =>
  request<RelinkHistoryItem>(`${BASE}/${historyId}`);

/** 항목 id↑ */
export const getRelinkItems = (historyId: number, params: { page: number; size: number }) =>
  request<PageResponse<RelinkItem>>(`${BASE}/${historyId}/items`, {
    query: { page: params.page, size: params.size },
  });

export const relinkKeys = {
  all: ['admin', 'apartment', 'relinks'] as const,
  list: (params: { aptSeq?: string; status?: RelinkStatus; page: number }) =>
    ['admin', 'apartment', 'relinks', 'list', params] as const,
  detail: (historyId: number) => ['admin', 'apartment', 'relinks', 'detail', historyId] as const,
  items: (historyId: number, page: number) =>
    ['admin', 'apartment', 'relinks', 'items', historyId, page] as const,
};
