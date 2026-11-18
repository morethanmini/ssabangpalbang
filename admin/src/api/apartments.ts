import { request } from './client';

/**
 * 관리자 아파트 기준정보 API(S15P31F104-223). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * 타입의 nullable 표기는 DB 기준입니다(K-apt 행은 주소·시군구·법정동이 비어 있을 수 있음).
 * 225(미매칭)·227(검수·재연결) 화면도 이 타입·함수·쿼리 키를 그대로 씁니다.
 */
export type ApartmentSource = 'KAPT' | 'MANUAL';
export type DuplicateVerdict = 'NO_CANDIDATE' | 'DUPLICATE_SUSPECTED' | 'KAPT_LOAD_FAILED';
export type DuplicateMatchedBy = 'ROAD_ADDRESS' | 'NAME' | 'NAME_PARTIAL';
export type KaptLoadFailureReason = 'BASIC_INFO_NOT_FOUND' | 'GEOCODING_FAILED';

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface AdminApartmentListItem {
  id: number;
  complexCode: string;
  name: string;
  address: string | null;
  districtName: string | null;
  dongName: string | null;
  source: ApartmentSource;
  householdCount: number | null;
  updatedAt: string;
  /** 이 아파트에 붙은 저장 거래 수(취소·aptSeq 없는 옛 행 포함). 옛 백엔드는 키 없음 */
  linkedTransactionCount?: number;
  /** 그 거래의 서로 다른 aptSeq 수 */
  linkedAptSeqCount?: number;
  /** aptSeq 최대 5개(거래 수↓, aptSeq↑) */
  linkedAptSeqs?: string[];
}

export interface MatchingImpactWarning {
  code: 'MATCHING_MAY_CHANGE';
  affectedTransactions: number;
  fromThisApartment: number;
  fromOtherApartments: number;
  withoutSource: number;
  message: string;
}

export interface KaptLinkDecision {
  kaptCode: string;
  decision: 'CONVERTED' | 'DISTINCT';
  apartmentId: number | null;
  decidedBy: number | null;
  decidedAt: string;
  note: string | null;
}

/**
 * 매처가 비교하는 정제 값 하나(서버가 매처와 같은 함수로 계산). 화면은 key 문자열이 같은지만 봅니다.
 * - key: 비교용. 계산할 수 없으면 null(그때 display 도 null)
 * - display: 사람이 읽는 정제 값, raw: 툴팁용 원래 값
 */
export interface MatchKeyValue {
  key: string | null;
  display: string | null;
  raw: string | null;
}

/** 매칭 기준 값 3개(도로명 주소·법정동·단지명). 세 객체는 항상 있음 */
export interface MatchKeySet {
  roadAddress: MatchKeyValue;
  legalDong: MatchKeyValue;
  name: MatchKeyValue;
}

export interface KaptAlias {
  kaptCode: string;
  role: 'PRIMARY' | 'ABSORBED';
  name: string;
  address: string | null;
  /** ABSORBED 만 값, PRIMARY 는 null. 옛 백엔드는 키 없음 */
  matchKeys?: MatchKeySet | null;
}

export interface AdminApartmentDetail {
  id: number;
  complexCode: string;
  name: string;
  address: string | null;
  districtCode: string | null;
  districtName: string | null;
  dongName: string | null;
  legalDongCode: string | null;
  latitude: number;
  longitude: number;
  householdCount: number | null;
  completionYearMonth: string | null;
  parkingSpaceCount: number | null;
  source: ApartmentSource;
  sourceNote: string | null;
  /** admin_account.id (이름 조회 API 없음 → "관리자 #7") */
  createdBy: number | null;
  updatedBy: number | null;
  createdAt: string;
  updatedAt: string;
  kaptLinkDecision: KaptLinkDecision | null;
  kaptAliases: KaptAlias[];
  /** 등록(confirmDistinct)·수정 응답에서만 값이 있고 조회는 null */
  matchingWarning: MatchingImpactWarning | null;
  /** 아파트 행 기준 매칭 기준 값(파생 필드). 옛 백엔드는 키 없음 */
  matchKeys?: MatchKeySet | null;
}

export interface DuplicateCheckRequest {
  name: string;
  address: string;
  legalDongCode: string;
}

export interface DuplicateCandidate {
  apartmentId: number;
  name: string;
  address: string | null;
  source: ApartmentSource;
  matchedBy: DuplicateMatchedBy;
}

export interface KaptLoadFailure {
  kaptCode: string;
  kaptName: string | null;
  reasonCode: KaptLoadFailureReason;
  gapId: number;
}

export interface DuplicateCheckResult {
  verdict: DuplicateVerdict;
  candidates: DuplicateCandidate[];
  kaptLoadFailures: KaptLoadFailure[];
  /** 200 응답에만 키가 있음. 등록 409 data 에는 키 자체가 없음 */
  matchingWarning?: MatchingImpactWarning | null;
}

export interface GeocodeCandidate {
  roadAddress: string | null;
  jibunAddress: string | null;
  legalDongCode: string | null;
  latitude: number;
  longitude: number;
}

export interface ManualApartmentBody {
  name: string;
  address: string;
  legalDongCode: string;
  districtName: string;
  dongName: string;
  latitude: number;
  longitude: number;
  householdCount: number | null;
  completionYearMonth: string | null;
  parkingSpaceCount: number | null;
  sourceNote: string;
}

export interface CreateApartmentBody extends ManualApartmentBody {
  confirmDistinct?: boolean;
  confirmedCandidateIds?: number[];
}

export interface KaptDuplicateItem {
  gapId: number;
  kaptCode: string;
  kaptName: string | null;
  address: string | null;
  candidateApartmentIds: number[];
  lastSeenAt: string;
}

export interface ApartmentSearchParams {
  keyword?: string;
  districtCode?: string;
  source?: ApartmentSource;
  page?: number;
  size?: number;
}

const BASE = '/apartment/apartments';

/** 목록·검색. 정렬은 서버 고정(updatedAt↓, id↓) */
export const searchApartments = (params: ApartmentSearchParams = {}) =>
  request<PageResponse<AdminApartmentListItem>>(BASE, {
    query: {
      keyword: params.keyword?.trim() || undefined,
      districtCode: params.districtCode,
      source: params.source,
      page: params.page ?? 0,
      size: params.size ?? 20,
    },
  });

export const getApartment = (id: number) => request<AdminApartmentDetail>(`${BASE}/${id}`);

export const checkApartmentDuplicate = (body: DuplicateCheckRequest) =>
  request<DuplicateCheckResult>(`${BASE}/duplicate-check`, { method: 'POST', body });

export const geocodeAddress = (address: string) =>
  request<{ candidates: GeocodeCandidate[] }>(`${BASE}/geocode`, {
    method: 'POST',
    body: { address },
  });

export const createApartment = (body: CreateApartmentBody) =>
  request<AdminApartmentDetail>(BASE, { method: 'POST', body });

/** 전체 교체(PATCH). 선택값을 비우면 null 로 보냅니다. */
export const updateApartment = (id: number, body: ManualApartmentBody) =>
  request<AdminApartmentDetail>(`${BASE}/${id}`, { method: 'PATCH', body });

export const getKaptDuplicates = () => request<KaptDuplicateItem[]>(`${BASE}/kapt-duplicates`);

export const convertToKapt = (manualId: number, body: { kaptCode: string; note?: string }) =>
  request<AdminApartmentDetail>(`${BASE}/${manualId}/convert`, { method: 'POST', body });

export const confirmKaptDistinct = (kaptCode: string, body: { note?: string }) =>
  request<KaptLinkDecision>(`${BASE}/kapt-duplicates/${encodeURIComponent(kaptCode)}/distinct`, {
    method: 'POST',
    body,
  });

/**
 * 쿼리 키. 모두 ['admin', 'apartment'] 로 시작해 로그아웃·세션 만료 때 비워집니다.
 * 225 는 ['admin','apartment','transaction-gaps',…], 227 은 ['admin','apartment','transaction-links'|'relinks',…].
 * 병합·이관·전환 성공 뒤: 사라진 id 의 detail 을 removeQueries → invalidateQueries({ queryKey: apartmentKeys.all }).
 */
export const apartmentKeys = {
  all: ['admin', 'apartment'] as const,
  lists: () => ['admin', 'apartment', 'apartments', 'list'] as const,
  list: (params: ApartmentSearchParams) =>
    ['admin', 'apartment', 'apartments', 'list', params] as const,
  detail: (id: number) => ['admin', 'apartment', 'apartments', 'detail', id] as const,
  kaptDuplicates: () => ['admin', 'apartment', 'apartments', 'kapt-duplicates'] as const,
  mergeHistory: (id: number) => ['admin', 'apartment', 'apartments', 'merge-history', id] as const,
  mergeCandidates: (districtCode: string | null) =>
    ['admin', 'apartment', 'apartments', 'merge-candidates', districtCode] as const,
};
