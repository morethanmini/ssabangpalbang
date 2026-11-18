/**
 * 공개 리포트 복합 필터(날짜·시/구/단지·정렬)의 상태와 검증.
 *
 * 목록 API와 화면이 아직 없어 서버 쿼리 파라미터는 만들지 않는다. 공개·삭제·철회 여부의 판정은
 * 서버 책임이고, 여기서는 사용자가 고른 표시 조건만 다룬다. 날짜는 한국 날짜 문자열(YYYY-MM-DD)이다.
 */

/** 기간 기준: 임장 방문일 / 리포트 작성(생성)일. */
export type PublicReportDateBasis = 'VISITED' | 'CREATED';
export type PublicReportSort = 'LATEST' | 'OLDEST';

export interface PublicReportFilter {
  dateBasis: PublicReportDateBasis;
  /** 포함 시작일. null이면 제한 없음. */
  from: string | null;
  /** 포함 종료일. null이면 제한 없음. */
  to: string | null;
  cityCode: string | null;
  districtCode: string | null;
  apartmentId: number | null;
  sort: PublicReportSort;
}

export type PublicReportFilterError =
  | 'INVALID_DATE'
  | 'RANGE_REVERSED'
  | 'RANGE_IN_FUTURE'
  | 'RANGE_TOO_LONG'
  | 'DISTRICT_REQUIRES_CITY'
  | 'APARTMENT_REQUIRES_DISTRICT';

/** 기간 한도(일). 너무 넓은 기간은 사실상 전체 조회라 의미가 없어 제한한다. */
export const MAX_RANGE_DAYS = 366;

export const DEFAULT_PUBLIC_REPORT_FILTER: PublicReportFilter = {
  dateBasis: 'VISITED',
  from: null,
  to: null,
  cityCode: null,
  districtCode: null,
  apartmentId: null,
  sort: 'LATEST',
};

const DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;

/** 실제로 존재하는 날짜면 UTC 자정 기준 일 번호를, 아니면 null. */
function toDayNumber(value: string): number | null {
  const match = DATE_PATTERN.exec(value);
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const time = Date.UTC(year, month - 1, day);
  const date = new Date(time);
  if (date.getUTCFullYear() !== year || date.getUTCMonth() !== month - 1 || date.getUTCDate() !== day) {
    return null;
  }
  return time / 86_400_000;
}

/** `today`는 호출자가 넘기는 한국 기준 오늘(YYYY-MM-DD). 시계에 의존하지 않아 테스트가 결정적이다. */
export function validatePublicReportFilter(
  filter: PublicReportFilter,
  today: string,
): PublicReportFilterError[] {
  const errors: PublicReportFilterError[] = [];
  const todayNumber = toDayNumber(today);
  const from = filter.from === null ? null : toDayNumber(filter.from);
  const to = filter.to === null ? null : toDayNumber(filter.to);

  if ((filter.from !== null && from === null) || (filter.to !== null && to === null)) {
    errors.push('INVALID_DATE');
  } else {
    if (from !== null && to !== null && from > to) errors.push('RANGE_REVERSED');
    if (
      todayNumber !== null &&
      ((from !== null && from > todayNumber) || (to !== null && to > todayNumber))
    ) {
      errors.push('RANGE_IN_FUTURE');
    }
    if (from !== null && to !== null && from <= to && to - from + 1 > MAX_RANGE_DAYS) {
      errors.push('RANGE_TOO_LONG');
    }
  }
  if (filter.districtCode !== null && filter.cityCode === null) errors.push('DISTRICT_REQUIRES_CITY');
  if (filter.apartmentId !== null && filter.districtCode === null) {
    errors.push('APARTMENT_REQUIRES_DISTRICT');
  }
  return errors;
}

/** 시를 바꾸면 구·단지를, 구를 바꾸면 단지를 해제한다(상위 조건과 어긋난 하위 선택을 남기지 않는다). */
export function selectCity(filter: PublicReportFilter, cityCode: string | null): PublicReportFilter {
  if (cityCode === filter.cityCode) return filter;
  return { ...filter, cityCode, districtCode: null, apartmentId: null };
}

export function selectDistrict(
  filter: PublicReportFilter,
  districtCode: string | null,
): PublicReportFilter {
  if (districtCode === filter.districtCode) return filter;
  return { ...filter, districtCode, apartmentId: null };
}

export function selectApartment(
  filter: PublicReportFilter,
  apartmentId: number | null,
): PublicReportFilter {
  return { ...filter, apartmentId };
}

export function setDateRange(
  filter: PublicReportFilter,
  from: string | null,
  to: string | null,
): PublicReportFilter {
  return { ...filter, from, to };
}

export function activeConditionCount(filter: PublicReportFilter): number {
  let count = 0;
  if (filter.from !== null || filter.to !== null) count += 1;
  if (filter.cityCode !== null) count += 1;
  if (filter.apartmentId !== null || filter.districtCode !== null) count += 1;
  if (filter.sort !== DEFAULT_PUBLIC_REPORT_FILTER.sort) count += 1;
  return count;
}

export function isFilterEmpty(filter: PublicReportFilter): boolean {
  return activeConditionCount(filter) === 0;
}

/**
 * 모달 상태: 적용된 값(applied)과 편집 중 초안(draft)을 분리한다.
 * 열기는 적용값으로 초안을 만들고, 취소는 초안을 버리며, 적용은 검증을 통과해야 반영된다.
 */
export interface PublicReportFilterModalState {
  applied: PublicReportFilter;
  draft: PublicReportFilter;
}

export function createModalState(applied: PublicReportFilter): PublicReportFilterModalState {
  return { applied, draft: applied };
}

export function editDraft(
  state: PublicReportFilterModalState,
  draft: PublicReportFilter,
): PublicReportFilterModalState {
  return { ...state, draft };
}

export function cancelDraft(state: PublicReportFilterModalState): PublicReportFilterModalState {
  return { applied: state.applied, draft: state.applied };
}

/** 초기화는 초안만 기본값으로 되돌린다. 적용 전에는 기존 목록이 그대로 유지된다. */
export function resetDraft(state: PublicReportFilterModalState): PublicReportFilterModalState {
  return { ...state, draft: DEFAULT_PUBLIC_REPORT_FILTER };
}

export type ApplyResult =
  | { ok: true; state: PublicReportFilterModalState }
  | { ok: false; errors: PublicReportFilterError[] };

export function applyDraft(state: PublicReportFilterModalState, today: string): ApplyResult {
  const errors = validatePublicReportFilter(state.draft, today);
  if (errors.length > 0) return { ok: false, errors };
  return { ok: true, state: { applied: state.draft, draft: state.draft } };
}

const BASIS_LABEL: Record<PublicReportDateBasis, string> = {
  VISITED: '방문일',
  CREATED: '작성일',
};

/** 선택한 조건을 칩으로 보여 주기 위한 라벨. 지역·단지 이름은 호출자가 이름 조회 함수로 푼다. */
export function describeActiveConditions(
  filter: PublicReportFilter,
  names: {
    city?: (code: string) => string | undefined;
    district?: (code: string) => string | undefined;
    apartment?: (id: number) => string | undefined;
  } = {},
): string[] {
  const labels: string[] = [];
  if (filter.from !== null || filter.to !== null) {
    labels.push(`${BASIS_LABEL[filter.dateBasis]} ${filter.from ?? '처음'} ~ ${filter.to ?? '오늘'}`);
  }
  if (filter.cityCode !== null) labels.push(names.city?.(filter.cityCode) ?? filter.cityCode);
  if (filter.districtCode !== null) {
    labels.push(names.district?.(filter.districtCode) ?? filter.districtCode);
  }
  if (filter.apartmentId !== null) {
    labels.push(names.apartment?.(filter.apartmentId) ?? `단지 ${filter.apartmentId}`);
  }
  if (filter.sort !== DEFAULT_PUBLIC_REPORT_FILTER.sort) labels.push('오래된 순');
  return labels;
}
