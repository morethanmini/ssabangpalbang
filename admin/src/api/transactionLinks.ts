import type { MatchKeySet, PageResponse } from './apartments';
import { request } from './client';

/**
 * 관리자 저장 실거래 연결 검수 API(S15P31F104-226, 화면 227). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * 연결 = 저장 거래를 (aptSeq, 동, 아파트)로 묶은 단위. 목록 정렬은 서버 고정(부분일치 → 이름 일치 → 그 밖, 거래 수↓)이라
 * 화면이 다시 정렬하지 않습니다. 차이 경고는 "확인 필요" 표시이며 확정 판정이 아닙니다.
 */
export type MatchMethod = 'MANUAL_RULE' | 'ROAD_ADDRESS' | 'NAME' | 'NAME_PARTIAL';
export type LinkReviewStatus = 'UNREVIEWED' | 'CONFIRMED' | 'ON_HOLD' | 'STALE';
export type StorableReviewStatus = Exclude<LinkReviewStatus, 'STALE'>;
export type SourceWarningCode = 'ADDRESS_MISMATCH' | 'BUILD_YEAR_GAP' | 'MULTIPLE_ROAD_CANDIDATES';

export const MATCH_METHODS: readonly MatchMethod[] = [
  'MANUAL_RULE',
  'ROAD_ADDRESS',
  'NAME',
  'NAME_PARTIAL',
];
export const LINK_REVIEW_STATUSES: readonly LinkReviewStatus[] = [
  'UNREVIEWED',
  'CONFIRMED',
  'ON_HOLD',
  'STALE',
];
export const SOURCE_WARNING_CODES: readonly SourceWarningCode[] = [
  'ADDRESS_MISMATCH',
  'BUILD_YEAR_GAP',
  'MULTIPLE_ROAD_CANDIDATES',
];

export interface TransactionLinkFilter {
  districtCode?: string;
  aptSeq?: string;
  matchMethod?: MatchMethod;
  matcherVersion?: string;
  reviewStatus?: LinkReviewStatus;
  warning?: SourceWarningCode;
  sourceAvailable?: boolean;
  /** 그 아파트에 붙은 연결만(1 이상) */
  apartmentId?: number;
  page?: number;
  size?: number;
}

export interface TransactionLinkApartment {
  id: number;
  name: string;
  address: string | null;
  completionYearMonth: string | null;
  legalDongCode: string | null;
  /** 연결 아파트 행 기준 매칭 기준 값(224 상세 matchKeys 와 같은 계산). 옛 백엔드는 키 없음 */
  matchKeys?: MatchKeySet | null;
}

export interface TransactionLinkSourceSample {
  sourceId: number;
  dedupKey: string | null;
  aptNm: string | null;
  umdNm: string | null;
  legalDongCode: string | null;
  roadAddress: string | null;
  jibun: string | null;
  buildYear: string | null;
  /** 원문 표본 기준 매칭 기준 값. 옛 백엔드는 키 없음 */
  matchKeys?: MatchKeySet | null;
}

export interface TransactionLinkItem {
  aptSeq: string;
  /** '' = 단지 전체(연결 동: 살아 있는 동 규칙이 있는 동이면 그 동) */
  aptDong: string;
  apartment: TransactionLinkApartment;
  transactionCount: number;
  /** 사전순. 모르는 값은 원문 그대로 표시 */
  matchMethods: string[];
  matcherVersions: string[];
  /** 모든 거래에 원문 있음 */
  sourceAvailable: boolean;
  sourceMissingCount: number;
  /** 원문이 없거나 payload 를 읽지 못하면 null */
  sourceSample: TransactionLinkSourceSample | null;
  /** SourceWarningCode. 원문이 없으면 [] */
  warnings: string[];
  roadCandidateIds: number[];
  reviewStatus: LinkReviewStatus;
  /** "ADMIN:9" */
  reviewedBy: string | null;
  reviewedAt: string | null;
  reviewNote: string | null;
  activeRuleId: number | null;
}

export interface LinkTransactionItem {
  id: number;
  dedupKey: string;
  apartmentId: number;
  dealDate: string;
  exclusiveArea: number;
  price: number | null;
  floor: number | null;
  aptDong: string;
  canceled: boolean;
  canceledDate: string | null;
  matchMethod: string | null;
  matcherVersion: string | null;
  sourceAvailable: boolean;
  sourceId: number | null;
  /** 원문 payload 전체. 화면은 필요한 문자열 키만 읽습니다 */
  source: Record<string, unknown> | null;
}

export interface LinkReviewRequest {
  aptSeq: string;
  aptDong: string;
  apartmentId: number;
  status: StorableReviewStatus;
  note?: string;
}

export interface LinkReviewResponse {
  aptSeq: string;
  aptDong: string;
  apartmentId: number;
  status: StorableReviewStatus;
  reviewedBy: string;
  reviewedAt: string;
  note: string | null;
  basisMatcherVersion: string;
  basisRuleId: number | null;
  basisSourceMaxId: number | null;
}

export interface LinkTransactionParams {
  /** 비우면 모든 동 */
  aptDong?: string;
  apartmentId?: number;
  page?: number;
  size?: number;
}

const BASE = '/apartment/transaction-links';

export const getTransactionLinks = (filter: TransactionLinkFilter = {}) =>
  request<PageResponse<TransactionLinkItem>>(BASE, {
    query: {
      districtCode: filter.districtCode,
      aptSeq: filter.aptSeq,
      matchMethod: filter.matchMethod,
      matcherVersion: filter.matcherVersion,
      reviewStatus: filter.reviewStatus,
      warning: filter.warning,
      sourceAvailable: filter.sourceAvailable,
      apartmentId: filter.apartmentId,
      page: filter.page ?? 0,
      size: filter.size ?? 20,
    },
  });

export const getLinkTransactions = (aptSeq: string, params: LinkTransactionParams = {}) =>
  request<PageResponse<LinkTransactionItem>>(`${BASE}/${encodeURIComponent(aptSeq)}/transactions`, {
    query: {
      aptDong: params.aptDong || undefined,
      apartmentId: params.apartmentId,
      page: params.page ?? 0,
      size: params.size ?? 20,
    },
  });

export const saveLinkReview = (body: LinkReviewRequest) =>
  request<LinkReviewResponse>(`${BASE}/review`, { method: 'PUT', body });

export const transactionLinkKeys = {
  all: ['admin', 'apartment', 'transaction-links'] as const,
  list: (filter: TransactionLinkFilter) =>
    ['admin', 'apartment', 'transaction-links', 'list', filter] as const,
  transactions: (aptSeq: string, aptDong: string, apartmentId: number, page: number) =>
    [
      'admin',
      'apartment',
      'transaction-links',
      'transactions',
      { aptSeq, aptDong, apartmentId, page },
    ] as const,
};
