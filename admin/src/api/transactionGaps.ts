import type { MatchKeySet, PageResponse } from './apartments';
import { request } from './client';
import type { SourceWarningCode } from './transactionLinks';

/**
 * 관리자 미매칭 실거래(결손) API(S15P31F104-207, 화면 225). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * - 묶음 조회는 aptSeq 단위이고 정렬은 서버 고정(미매칭 건수↓, 같으면 aptSeq↑)이라 화면이 다시 정렬하지 않습니다.
 * - reasonCode 필터를 주면 건수뿐 아니라 이름·동·월·사유·후보 집계도 그 사유 결손만으로 만듭니다.
 * - aptSeq 필터(정확 일치, 2026-10-27 BE 추가)를 주면 0 또는 1행이며, 작업 화면 요약은 이 값만 씁니다.
 */
export type GapReasonCode =
  'APARTMENT_NOT_FOUND' | 'AMBIGUOUS_MATCH' | 'REVIEW_REQUIRED' | 'INVALID_FIELD' | 'PARSE_ERROR';

export const GAP_REASON_CODES: readonly GapReasonCode[] = [
  'REVIEW_REQUIRED',
  'AMBIGUOUS_MATCH',
  'APARTMENT_NOT_FOUND',
  'INVALID_FIELD',
  'PARSE_ERROR',
];

export interface CandidateWarning {
  apartmentId: number;
  /** false 면 병합·삭제로 사라진 후보(이름·주소·준공연월 null, warnings []) */
  exists: boolean;
  apartmentName: string | null;
  address: string | null;
  completionYearMonth: string | null;
  /** SourceWarningCode. 모르는 값은 원래 이름으로 표시, 원문을 못 읽으면 [] */
  warnings: (SourceWarningCode | string)[];
}

/** 대표 원문을 지금 아파트·수동 규칙(매처 스냅샷)으로 다시 판정한 결과 */
export interface MatchVerdict {
  matched: boolean;
  /** matched 일 때 MANUAL_RULE·ROAD_ADDRESS·NAME */
  matchMethod: string | null;
  apartmentId: number | null;
  /** 미매칭일 때 APARTMENT_NOT_FOUND·AMBIGUOUS_MATCH·REVIEW_REQUIRED·INVALID_FIELD */
  reasonCode: string | null;
  /** 미매칭 후보(최대 5). matched 면 [] */
  candidateApartmentIds: number[];
}

/** 묶음 대표 원문의 매칭 기준 값 + 같은 값의 아파트 + 지금 판정 */
export interface MatchKeyCompare {
  source: MatchKeySet;
  /** 묶음 결손들의 서로 다른 기준 값 조합 수(≥1) */
  sourceVariantCount: number;
  /** 도로명 주소 키가 같은 아파트(흡수 별칭 포함, id↑) */
  sameRoadApartmentIds: number[];
  /** 법정동+단지명 키가 같은 아파트 */
  sameNameApartmentIds: number[];
  verdict: MatchVerdict;
}

export interface TransactionGapGroupFilter {
  /** 정확 일치(trim). 빈 값은 필터 없음, 20자 초과는 400 */
  aptSeq?: string;
  districtCode?: string;
  reasonCode?: GapReasonCode;
  page?: number;
  size?: number;
}

export interface TransactionGapGroup {
  aptSeq: string;
  /** 필터에 맞는 PENDING 결손 수 */
  pendingGapCount: number;
  lastSeenAt: string;
  /** 원문 표기 그대로, 많이 나온 순, 최대 10 */
  aptNames: string[];
  sigunguCodes: string[];
  legalDongs: { code: string; name: string | null }[];
  /** "역삼로 314"(시군구 없음) */
  roadAddresses: string[];
  /** 원문 보관(207) 이후 수집분만 */
  jibuns: string[];
  buildYears: string[];
  /** "" = 동 없음 */
  countsByDong: Record<string, number>;
  /** yyyyMM */
  countsByMonth: Record<string, number>;
  countsByReason: Record<string, number>;
  candidateApartmentIds: number[];
  /** candidateApartmentIds 순서, 후보별 경고 합집합 */
  candidateWarnings: CandidateWarning[];
  activeRules: {
    ruleId: number;
    aptDong: string;
    apartmentId: number;
    apartmentName: string | null;
  }[];
  storedTransactionCount: number;
  linkedApartments: { apartmentId: number; name: string; transactionCount: number }[];
  /** 읽을 수 있는 원문이 없으면 null. 옛 백엔드는 키 없음 */
  matchKeyCompare?: MatchKeyCompare | null;
}

export interface TransactionGapFilter {
  aptSeq?: string;
  /** 빈 값이면 거르지 않음("동 없음"만 거를 방법은 없음) */
  aptDong?: string;
  fromYm?: string;
  toYm?: string;
  reasonCode?: GapReasonCode;
  page?: number;
  size?: number;
}

export interface TransactionGap {
  id: number;
  gapKey: string;
  reasonCode: string;
  reasonDetail: string | null;
  triedKeys: string[];
  candidateApartmentIds: number[];
  candidateWarnings: CandidateWarning[];
  matcherVersion: string | null;
  retryCount: number;
  /** API 원문 필드(문자열). 읽지 못하면 {}. 화면은 필요한 문자열 키만 읽습니다 */
  payload: Record<string, unknown>;
  /** 비면 원문 미보관(207 배포 전 결손) */
  sourceRecordIds: number[];
  createdAt: string;
  lastSeenAt: string;
  lastRetriedAt: string | null;
}

export interface TransactionSourceRecord {
  id: number;
  contentHash: string;
  dedupKey: string | null;
  gapKey: string | null;
  lawdCode: string;
  dealYm: string;
  payload: Record<string, unknown>;
  firstSeenRunKey: string;
  lastSeenRunKey: string;
  firstSeenAt: string;
  lastSeenAt: string;
  seenCount: number;
}

export interface TransactionSourceResponse {
  key: string;
  keyType: 'DEDUP_KEY' | 'GAP_KEY';
  sourceAvailable: boolean;
  /** price 는 DB null 이면 0 으로 옵니다(화면은 0 을 "—"로) */
  storedTransaction: {
    id: number;
    apartmentId: number;
    matchMethod: string | null;
    price: number;
    canceled: boolean;
  } | null;
  /** 처음 관측순 */
  sources: TransactionSourceRecord[];
}

export interface ReprocessSummary {
  status: 'COMPLETED' | 'FAILED' | 'NOT_RUN';
  targeted: number;
  resolved: number;
  stillFailed: number;
  skipped: number;
  failedWithError: number;
  excluded: number;
}

export interface RecollectRequest {
  lawdCodes: string[];
  fromYm: string;
  toYm: string;
}

export interface RecollectResult {
  runKey: string;
  jobExecutionId: number;
  lawdCodes: string[];
  fromYm: string;
  toYm: string;
}

const GAPS = '/apartment/transaction-gaps';

export const getTransactionGapGroups = (filter: TransactionGapGroupFilter = {}) =>
  request<PageResponse<TransactionGapGroup>>(`${GAPS}/groups`, {
    query: {
      aptSeq: filter.aptSeq,
      districtCode: filter.districtCode,
      reasonCode: filter.reasonCode,
      page: filter.page ?? 0,
      size: filter.size ?? 20,
    },
  });

/** 최근 id 순 */
export const getTransactionGaps = (filter: TransactionGapFilter = {}) =>
  request<PageResponse<TransactionGap>>(GAPS, {
    query: {
      aptSeq: filter.aptSeq,
      aptDong: filter.aptDong || undefined,
      fromYm: filter.fromYm,
      toYm: filter.toYm,
      reasonCode: filter.reasonCode,
      page: filter.page ?? 0,
      size: filter.size ?? 20,
    },
  });

/** gapKey·dedupKey 중 하나만. 없으면 sources=[] */
export const getTransactionSources = (key: { gapKey: string } | { dedupKey: string }) =>
  request<TransactionSourceResponse>('/apartment/transaction-sources', {
    query: 'gapKey' in key ? { gapKey: key.gapKey } : { dedupKey: key.dedupKey },
  });

/** 202. 비동기 적재 Job 실행(공공데이터 호출) */
export const recollectTransactions = (body: RecollectRequest) =>
  request<RecollectResult>('/apartment/transactions/recollect', { method: 'POST', body });

export const transactionGapKeys = {
  all: ['admin', 'apartment', 'transaction-gaps'] as const,
  groups: (filter: TransactionGapGroupFilter) =>
    ['admin', 'apartment', 'transaction-gaps', 'groups', filter] as const,
  gaps: (filter: TransactionGapFilter) =>
    ['admin', 'apartment', 'transaction-gaps', 'list', filter] as const,
  sources: (gapKey: string) =>
    ['admin', 'apartment', 'transaction-gaps', 'sources', gapKey] as const,
  /** 224 checkApartmentDuplicate 결과(데이터를 바꾸지 않는 POST) */
  duplicateCheck: (input: { name: string; address: string; legalDongCode: string }) =>
    ['admin', 'apartment', 'transaction-gaps', 'duplicate-check', input] as const,
};
