import type { TransactionGapGroupFilter } from '@/api/transactionGaps';
import { isSeoulDistrictCode } from '@/constants/seoulDistricts';
import { LINK_APARTMENT_ID_PARAM, sanitizeReturnTo } from '@/pages/apartments/registerLink';
import type { RelinkScopeChoice } from '@/pages/transactions/matches/relinkLink';

/**
 * 미매칭 화면 주소 ↔ 상태.
 * - 목록: `/transactions/unmatched?districtCode=&page=` (화면 페이지 1부터, API 0부터). 사유 필터는 없습니다(옛 reasonCode 쿼리는 무시).
 * - 작업 화면: 같은 경로 + `aptSeq`(1~20자). 목록 조건은 "목록으로"용으로 함께 둡니다. 범위 복원 `scope=COMPLEX|DONG`·`aptDong`.
 * - 제외 목록: `/transactions/unmatched/exclusions?aptSeq=&includeDeleted=true`
 * 허용 밖 값(districtCode=abc·서울 25구 밖)은 무시하고 요청에 넣지 않습니다.
 */
export const UNMATCHED_PATH = '/transactions/unmatched';
export const EXCLUSIONS_PATH = '/transactions/unmatched/exclusions';
export const GROUP_PAGE_SIZE = 20;

const APT_SEQ_MAX = 20;
const APT_DONG_MAX = 30;
const PAGE_PATTERN = /^[1-9][0-9]{0,5}$/;

export type LinkScope = RelinkScopeChoice;

export interface UnmatchedListState {
  districtCode?: string;
  /** 화면 페이지(1부터) */
  page: number;
}

export interface UnmatchedParams {
  list: UnmatchedListState;
  /** 작업 화면 aptSeq(trim). 쿼리에 없으면 null */
  aptSeq: string | null;
  /** aptSeq 쿼리가 있는데 1~20자가 아님 → API 없이 404 */
  aptSeqInvalid: boolean;
  scope: LinkScope | null;
}

function readPage(value: string | null): number {
  return value !== null && PAGE_PATTERN.test(value) ? Number(value) : 1;
}

export function parseScope(params: URLSearchParams): LinkScope | null {
  const scope = params.get('scope');
  if (scope === 'COMPLEX') return { kind: 'COMPLEX' };
  if (scope === 'DONG') {
    const aptDong = params.get('aptDong')?.trim();
    if (aptDong && aptDong.length <= APT_DONG_MAX) return { kind: 'DONG', aptDong };
  }
  return null;
}

export function parseUnmatchedParams(search: string): UnmatchedParams {
  const params = new URLSearchParams(search);
  const list: UnmatchedListState = {
    page: readPage(params.get('page')),
  };
  const districtCode = params.get('districtCode');
  if (isSeoulDistrictCode(districtCode)) list.districtCode = districtCode;

  const rawAptSeq = params.get('aptSeq');
  const aptSeq = rawAptSeq?.trim() ?? null;
  const aptSeqValid = aptSeq !== null && aptSeq.length > 0 && aptSeq.length <= APT_SEQ_MAX;
  return {
    list,
    aptSeq: aptSeqValid ? aptSeq : null,
    aptSeqInvalid: rawAptSeq !== null && !aptSeqValid,
    scope: parseScope(params),
  };
}

/** URL 쿼리 문자열(앞의 ? 없음). 순서 고정, 1페이지는 생략 */
export function toUnmatchedSearch(state: {
  list: Partial<UnmatchedListState>;
  aptSeq?: string | null;
  scope?: LinkScope | null;
}): string {
  const params = new URLSearchParams();
  const { list } = state;
  if (list.districtCode) params.set('districtCode', list.districtCode);
  if (list.page && list.page > 1) params.set('page', String(list.page));
  const aptSeq = state.aptSeq?.trim();
  if (aptSeq) params.set('aptSeq', aptSeq);
  if (aptSeq && state.scope?.kind === 'COMPLEX') params.set('scope', 'COMPLEX');
  if (aptSeq && state.scope?.kind === 'DONG') {
    const aptDong = state.scope.aptDong.trim();
    if (aptDong && aptDong.length <= APT_DONG_MAX) {
      params.set('scope', 'DONG');
      params.set('aptDong', aptDong);
    }
  }
  return params.toString();
}

export function listUrl(list: Partial<UnmatchedListState> = {}): string {
  const search = toUnmatchedSearch({ list });
  return search ? `${UNMATCHED_PATH}?${search}` : UNMATCHED_PATH;
}

/** 목록 조건을 유지한 작업 화면 주소 */
export function workspaceUrl(
  list: Partial<UnmatchedListState>,
  aptSeq: string,
  scope: LinkScope | null = null,
): string {
  return `${UNMATCHED_PATH}?${toUnmatchedSearch({ list, aptSeq, scope })}`;
}

/** 목록 화면 → API 요청(페이지 0부터) */
export function toGroupRequest(list: UnmatchedListState): TransactionGapGroupFilter {
  const request: TransactionGapGroupFilter = { page: list.page - 1, size: GROUP_PAGE_SIZE };
  if (list.districtCode) request.districtCode = list.districtCode;
  return request;
}

/** 필터 하나를 바꾸면 1페이지로 */
export function updateListState(
  list: UnmatchedListState,
  patch: Partial<Pick<UnmatchedListState, 'districtCode'>>,
): UnmatchedListState {
  const next: UnmatchedListState = { ...list, ...patch, page: 1 };
  if (!next.districtCode) delete next.districtCode;
  return next;
}

export function hasListFilter(list: UnmatchedListState): boolean {
  return Boolean(list.districtCode);
}

/** 서버 순서 그대로의 순위(#1부터, 페이지 이어서). page 는 화면 페이지(1부터) */
export function groupRank(page: number, size: number, index: number): number {
  return (Math.max(page, 1) - 1) * size + index + 1;
}

/**
 * 224 등록·227 재연결로 넘길 returnTo: 현재 주소에서 linkApartmentId 를 뺀 값(라우터 기준 경로).
 * sanitizeReturnTo 를 통과하지 못하면 null.
 */
export function returnToFromLocation(pathname: string, search: string): string | null {
  const params = new URLSearchParams(search);
  params.delete(LINK_APARTMENT_ID_PARAM);
  const query = params.toString();
  return sanitizeReturnTo(query ? `${pathname}?${query}` : pathname);
}

export interface ExclusionListState {
  aptSeq?: string;
  includeDeleted: boolean;
}

export function parseExclusionParams(search: string): ExclusionListState {
  const params = new URLSearchParams(search);
  const state: ExclusionListState = { includeDeleted: params.get('includeDeleted') === 'true' };
  const aptSeq = params.get('aptSeq')?.trim();
  if (aptSeq && aptSeq.length <= APT_SEQ_MAX) state.aptSeq = aptSeq;
  return state;
}

export function exclusionListUrl(state: Partial<ExclusionListState> = {}): string {
  const params = new URLSearchParams();
  const aptSeq = state.aptSeq?.trim();
  if (aptSeq) params.set('aptSeq', aptSeq);
  if (state.includeDeleted) params.set('includeDeleted', 'true');
  const query = params.toString();
  return query ? `${EXCLUSIONS_PATH}?${query}` : EXCLUSIONS_PATH;
}

const YM_PATTERN = /^[0-9]{4}(0[1-9]|1[0-2])$/;

/** 결손 목록 기간 필터(YYYYMM, 비우면 조건 없음). 형식 오류·From>To 는 입력 단계에서 막습니다 */
export function gapPeriodErrors(fromYm: string, toYm: string): { fromYm?: string; toYm?: string } {
  const errors: { fromYm?: string; toYm?: string } = {};
  const from = fromYm.trim();
  const to = toYm.trim();
  if (from && !YM_PATTERN.test(from)) errors.fromYm = 'YYYYMM';
  if (to && !YM_PATTERN.test(to)) errors.toYm = 'YYYYMM';
  if (!errors.fromYm && !errors.toYm && from && to && from > to) errors.fromYm = '시작 > 끝';
  return errors;
}
