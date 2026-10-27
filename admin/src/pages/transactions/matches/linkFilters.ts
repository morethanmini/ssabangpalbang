import {
  LINK_REVIEW_STATUSES,
  MATCH_METHODS,
  SOURCE_WARNING_CODES,
  type LinkReviewStatus,
  type MatchMethod,
  type SourceWarningCode,
  type TransactionLinkFilter,
} from '@/api/transactionLinks';
import { isSeoulDistrictCode } from '@/constants/seoulDistricts';

/**
 * 검수 목록 필터 ↔ URL 쿼리. 화면 페이지는 1부터, API 는 0부터입니다.
 * URL 의 허용 밖 값(예: reviewStatus=FOO, districtCode=abc)은 무시하고 요청에 넣지 않습니다.
 * 상단 "의심 연결" 구역은 자체 페이지(suspectPage)를 씁니다.
 */
export const LINK_LIST_PATH = '/transactions/matches';
export const LINK_PAGE_SIZE = 20;
export const SUSPECT_PAGE_SIZE = 10;
export const SUSPECT_WARNING: SourceWarningCode = 'MULTIPLE_ROAD_CANDIDATES';
export const MATCHER_VERSION_OPTIONS = ['match-v1', 'match-v2'] as const;

const APT_SEQ_MAX = 20;
const MATCHER_VERSION_PATTERN = /^[A-Za-z0-9._-]{1,20}$/;
const PAGE_PATTERN = /^[1-9][0-9]{0,5}$/;

export interface LinkFilters {
  districtCode?: string;
  aptSeq?: string;
  matchMethod?: MatchMethod;
  matcherVersion?: string;
  reviewStatus?: LinkReviewStatus;
  warning?: SourceWarningCode;
  sourceAvailable?: boolean;
  /** 화면 페이지(1부터) */
  page: number;
  /** 의심 연결 구역 페이지(1부터) */
  suspectPage: number;
}

export type LinkFilterField = Exclude<keyof LinkFilters, 'page' | 'suspectPage'>;

function oneOf<T extends string>(value: string | null, allowed: readonly T[]): T | undefined {
  return value !== null && (allowed as readonly string[]).includes(value)
    ? (value as T)
    : undefined;
}

function readPage(value: string | null): number {
  return value !== null && PAGE_PATTERN.test(value) ? Number(value) : 1;
}

export function parseLinkFilters(search: string): LinkFilters {
  const params = new URLSearchParams(search);
  const filters: LinkFilters = {
    page: readPage(params.get('page')),
    suspectPage: readPage(params.get('suspectPage')),
  };
  const districtCode = params.get('districtCode');
  if (isSeoulDistrictCode(districtCode)) filters.districtCode = districtCode;
  const aptSeq = params.get('aptSeq')?.trim();
  if (aptSeq && aptSeq.length <= APT_SEQ_MAX) filters.aptSeq = aptSeq;
  const matchMethod = oneOf(params.get('matchMethod'), MATCH_METHODS);
  if (matchMethod) filters.matchMethod = matchMethod;
  const matcherVersion = params.get('matcherVersion')?.trim();
  if (matcherVersion && MATCHER_VERSION_PATTERN.test(matcherVersion))
    filters.matcherVersion = matcherVersion;
  const reviewStatus = oneOf(params.get('reviewStatus'), LINK_REVIEW_STATUSES);
  if (reviewStatus) filters.reviewStatus = reviewStatus;
  const warning = oneOf(params.get('warning'), SOURCE_WARNING_CODES);
  if (warning) filters.warning = warning;
  const sourceAvailable = params.get('sourceAvailable');
  if (sourceAvailable === 'true') filters.sourceAvailable = true;
  if (sourceAvailable === 'false') filters.sourceAvailable = false;
  return filters;
}

/** URL 쿼리 문자열(앞의 ? 없음). 순서 고정, 1페이지는 생략 */
export function toLinkFilterSearch(filters: Partial<LinkFilters>): string {
  const params = new URLSearchParams();
  if (filters.districtCode) params.set('districtCode', filters.districtCode);
  if (filters.aptSeq) params.set('aptSeq', filters.aptSeq);
  if (filters.matchMethod) params.set('matchMethod', filters.matchMethod);
  if (filters.matcherVersion) params.set('matcherVersion', filters.matcherVersion);
  if (filters.reviewStatus) params.set('reviewStatus', filters.reviewStatus);
  if (filters.warning) params.set('warning', filters.warning);
  if (filters.sourceAvailable !== undefined)
    params.set('sourceAvailable', String(filters.sourceAvailable));
  if (filters.page && filters.page > 1) params.set('page', String(filters.page));
  if (filters.suspectPage && filters.suspectPage > 1)
    params.set('suspectPage', String(filters.suspectPage));
  return params.toString();
}

/** 화면 필터 → API 요청(페이지 0부터) */
export function toLinkListRequest(
  filters: LinkFilters,
  size: number = LINK_PAGE_SIZE,
): TransactionLinkFilter {
  const request: TransactionLinkFilter = { page: filters.page - 1, size };
  if (filters.districtCode) request.districtCode = filters.districtCode;
  if (filters.aptSeq) request.aptSeq = filters.aptSeq;
  if (filters.matchMethod) request.matchMethod = filters.matchMethod;
  if (filters.matcherVersion) request.matcherVersion = filters.matcherVersion;
  if (filters.reviewStatus) request.reviewStatus = filters.reviewStatus;
  if (filters.warning) request.warning = filters.warning;
  if (filters.sourceAvailable !== undefined) request.sourceAvailable = filters.sourceAvailable;
  return request;
}

/**
 * 의심 연결 구역 요청: 지금 필터에서 경고만 MULTIPLE_ROAD_CANDIDATES 로 바꾸고 자체 페이지를 씁니다.
 * 본 목록이 이미 같은 경고로 걸러져 있으면 같은 결과라 구역을 숨깁니다(null).
 */
export function toSuspectRequest(filters: LinkFilters): TransactionLinkFilter | null {
  if (filters.warning === SUSPECT_WARNING) return null;
  return toLinkListRequest(
    { ...filters, warning: SUSPECT_WARNING, page: filters.suspectPage },
    SUSPECT_PAGE_SIZE,
  );
}

/** 필터 하나를 바꾸면 두 구역 모두 1페이지로 */
export function updateLinkFilters(
  filters: LinkFilters,
  patch: Partial<Omit<LinkFilters, 'page' | 'suspectPage'>>,
): LinkFilters {
  const next: LinkFilters = { ...filters, ...patch, page: 1, suspectPage: 1 };
  for (const key of Object.keys(patch) as LinkFilterField[]) {
    if (next[key] === undefined || next[key] === '') delete next[key];
  }
  return next;
}

export interface QuickView {
  key: string;
  label: string;
  field: 'warning' | 'reviewStatus';
  value: SourceWarningCode | LinkReviewStatus;
}

/** 빠른 보기(Ask First 1): 해당 필터 1개만 설정(다른 조건은 유지)하고 페이지를 처음으로 */
export const QUICK_VIEWS: readonly QuickView[] = [
  {
    key: 'multipleRoad',
    label: '같은 주소 후보 여러 개(충돌 의심)',
    field: 'warning',
    value: 'MULTIPLE_ROAD_CANDIDATES',
  },
  { key: 'addressMismatch', label: '주소 차이', field: 'warning', value: 'ADDRESS_MISMATCH' },
  { key: 'buildYearGap', label: '준공연도 차이', field: 'warning', value: 'BUILD_YEAR_GAP' },
  { key: 'unreviewed', label: '미검수', field: 'reviewStatus', value: 'UNREVIEWED' },
  { key: 'stale', label: '재검토 필요', field: 'reviewStatus', value: 'STALE' },
  { key: 'onHold', label: '보류', field: 'reviewStatus', value: 'ON_HOLD' },
];

export function applyQuickView(filters: LinkFilters, view: QuickView): LinkFilters {
  return updateLinkFilters(filters, { [view.field]: view.value });
}

export function isQuickViewActive(filters: LinkFilters, view: QuickView): boolean {
  return filters[view.field] === view.value;
}

export function hasLinkFilter(filters: LinkFilters): boolean {
  return Boolean(
    filters.districtCode ||
    filters.aptSeq ||
    filters.matchMethod ||
    filters.matcherVersion ||
    filters.reviewStatus ||
    filters.warning ||
    filters.sourceAvailable !== undefined,
  );
}

/** 경고 필터만 있고 시군구·aptSeq 가 없으면 느릴 수 있다는 안내 */
export function warningNeedsScopeHint(
  filters: Pick<LinkFilters, 'warning' | 'districtCode' | 'aptSeq'>,
): boolean {
  return Boolean(filters.warning && !filters.districtCode && !filters.aptSeq);
}

/** 다른 화면(225 "저장 거래 연결 보기" 등) → 검수 목록 */
export function buildLinkListUrl(filters: Partial<LinkFilters> = {}): string {
  const search = toLinkFilterSearch(filters);
  return search ? `${LINK_LIST_PATH}?${search}` : LINK_LIST_PATH;
}
