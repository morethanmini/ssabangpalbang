import type { ApartmentSource, MatchKeySet, PageResponse } from './apartments';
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

/**
 * aptSeq 묶음 거리 추천(geo-candidate-recommend). 대표 주소(최빈 지번, 없으면 최빈 도로명)의 카카오 좌표와 같은 법정동
 * 단지의 거리로 고른 최대 3개 + 근거. 확률·등급이 아니라 근거만 줍니다. GET 은 외부 호출·쓰기가 없고,
 * POST .../geocode 만 카카오를 부릅니다. 모르는 status·emptyReason 값은 문자열 그대로 받습니다.
 */
export type GapRecommendationStatus =
  'NOT_GEOCODED' | 'GEOCODED' | 'NOT_FOUND' | 'NO_ADDRESS' | 'SKIPPED_NO_APARTMENT' | 'FAILED';

export type GapRecommendationEmptyReason = 'NO_APARTMENT_IN_LEGAL_DONG' | 'NONE_WITHIN_RADIUS';

/** 지금 원문 기준 대표 값(원문·결손이 하나도 없으면 응답에서 null) */
export interface GapRecommendationRepresentative {
  /** 캐시가 채택한 주소 종류(GEOCODED 일 때만) */
  addressKind: 'JIBUN' | 'ROAD' | (string & {}) | null;
  /** "서울특별시 노원구 중계동 502-1" */
  jibunAddress: string | null;
  jibunCount: number | null;
  /** "서울특별시 노원구 동일로207길 17" */
  roadAddress: string | null;
  roadCount: number | null;
  /** 계산에 쓴 원문 건수(gap_key 별 최신 1건) */
  addressTotal: number;
  legalDongCode: string | null;
  legalDongName: string | null;
  buildYear: string | null;
  /** 동 값이 숫자 3~4자리인 원문 건수 */
  numericDongCount: number;
}

export interface GapRecommendationGeocode {
  latitude: number;
  longitude: number;
  kakaoAddress: string | null;
  /** 카카오 road_address.building_name(참고용, 후보를 거르거나 정렬하지 않음) */
  buildingName: string | null;
  geocodedAt: string;
}

export interface GapRecommendationCandidate {
  /** 1~3 */
  rank: number;
  apartmentId: number;
  /** apartment.name·address 원래 값 */
  name: string;
  address: string;
  /** KAPT·MANUAL(모르는 값은 원래 문자열) */
  source: ApartmentSource | (string & {});
  legalDongCode: string;
  dongName: string;
  /** yyyy-MM */
  completionYearMonth: string | null;
  latitude: number;
  longitude: number;
  /** 대표 좌표 ↔ 단지 좌표 하버사인(정수 m) */
  distanceMeters: number;
  /** 반경 안 다른 후보와 거리 차 1m 미만 */
  distanceTied: boolean;
  /** |대표 buildYear − 준공연도| */
  buildYearDiff: number | null;
  /** 단지명의 단지·차수 번호(없거나 여러 개면 null) */
  complexNumber: number | null;
  /** 숫자 동 앞자리가 complexNumber 와 같은 원문 건수(complexNumber null 이면 null) */
  dongSeriesMatchCount: number | null;
  /** 이 aptSeq 로 이 단지에 저장된 거래 수 */
  linkedTransactionCount: number;
  /** 이 aptSeq PENDING 결손 candidateApartmentIds 합집합에 있음 */
  matcherCandidate: boolean;
  /** 이 aptSeq 의 삭제된 수동 규칙이 이 단지를 가리킴 */
  removedRule: boolean;
}

export interface GapRecommendation {
  aptSeq: string;
  status: GapRecommendationStatus | (string & {});
  /** 캐시 뒤 대표 주소가 바뀌었거나, SKIPPED 법정동에 단지가 생김 */
  stale: boolean;
  /** POST 응답에만 의미(이번 요청에서 카카오를 불렀는지). GET 은 항상 false */
  geocodeCalled: boolean;
  representative: GapRecommendationRepresentative | null;
  geocode: GapRecommendationGeocode | null;
  /** 최대 3개, GEOCODED 가 아니면 [] */
  candidates: GapRecommendationCandidate[];
  emptyReason: GapRecommendationEmptyReason | (string & {}) | null;
  nearestDistanceMeters: number | null;
  /** 3번째 후보와 1m 미만 차이로 잘린 후보 수 */
  hiddenTiedCount: number;
  maxDistanceMeters: number;
  failure: { errorCode: string; attemptCount: number; attemptedAt: string } | null;
}

/** POST .../geocode 503(카카오 장애·키 없음). data null */
export const GEOCODING_UNAVAILABLE_CODE = 'APARTMENT_GEOCODING_UNAVAILABLE';

const GAPS = '/apartment/transaction-gaps';

const recommendationsPath = (aptSeq: string) =>
  `${GAPS}/groups/${encodeURIComponent(aptSeq.trim())}/recommendations`;

/** 거리 추천 조회(외부 호출 없음). 캐시가 없으면 status=NOT_GEOCODED */
export const getGapRecommendations = (aptSeq: string) =>
  request<GapRecommendation>(recommendationsPath(aptSeq));

/** 대표 주소 지오코딩(카카오) 후 같은 형식으로 돌려줍니다. force 면 대표 주소가 같아도 다시 호출. XSRF 는 client 가 붙입니다 */
export const geocodeGapRecommendations = (aptSeq: string, options: { force?: boolean } = {}) =>
  request<GapRecommendation>(`${recommendationsPath(aptSeq)}/geocode`, {
    method: 'POST',
    body: { force: options.force ?? false },
  });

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

export const transactionGapKeys = {
  all: ['admin', 'apartment', 'transaction-gaps'] as const,
  groups: (filter: TransactionGapGroupFilter) =>
    ['admin', 'apartment', 'transaction-gaps', 'groups', filter] as const,
  gaps: (filter: TransactionGapFilter) =>
    ['admin', 'apartment', 'transaction-gaps', 'list', filter] as const,
  sources: (gapKey: string) =>
    ['admin', 'apartment', 'transaction-gaps', 'sources', gapKey] as const,
  /** 거리 추천(aptSeq 묶음). 규칙 적용 뒤 transactionGapKeys.all 무효화에 함께 걸립니다(연결 수·지운 규칙 갱신) */
  recommendations: (aptSeq: string) =>
    ['admin', 'apartment', 'transaction-gaps', 'recommendations', aptSeq.trim()] as const,
  /** 224 checkApartmentDuplicate 결과(데이터를 바꾸지 않는 POST) */
  duplicateCheck: (input: { name: string; address: string; legalDongCode: string }) =>
    ['admin', 'apartment', 'transaction-gaps', 'duplicate-check', input] as const,
};
