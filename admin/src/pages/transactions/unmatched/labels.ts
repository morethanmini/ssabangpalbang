/**
 * 미매칭 실거래 화면(ADMIN-FE-002)의 코드 → 라벨. 모르는 코드는 원래 값을 그대로 보여 줍니다(227 labelOf).
 * 결손을 특정 원인으로 단정하지 않습니다(copy.test.ts 가 여기 라벨에도 금지어를 검사).
 * 경고 라벨·설명(WARNING_*)과 범위 표시(scopeLabel)는 227 labels.ts 를, K-apt 수집 실패 사유 라벨은 224 copy.ts 를 그대로 씁니다.
 */
export { labelOf, scopeLabel } from '@/pages/transactions/matches/labels';
export {
  WARNING_DESCRIPTIONS,
  WARNING_LABELS,
  WARNING_SHORT_LABELS,
} from '@/pages/transactions/matches/labels';
export { KAPT_LOAD_FAILURE_REASON_LABELS } from '@/pages/apartments/copy';

/** 결손 사유(표·필터·태그). 판정 구분과 같은 이름을 씁니다 */
export const GAP_REASON_LABELS: Readonly<Record<string, string>> = {
  REVIEW_REQUIRED: '부분일치 확인 필요',
  AMBIGUOUS_MATCH: '후보 여러 개',
  APARTMENT_NOT_FOUND: '기존 단지를 찾지 못함',
  INVALID_FIELD: '원문 값 오류(필수 값·형식)',
  PARSE_ERROR: '원문 값 오류(해석 실패)',
};

export const REPROCESS_STATUS_LABELS: Readonly<Record<string, string>> = {
  COMPLETED: '끝남',
  FAILED: '중단됨',
  NOT_RUN: '실행 안 함',
};

export const EXCLUSION_SCOPE_LABELS: Readonly<Record<string, string>> = {
  TRANSACTION: '거래 1건',
  COMPLEX: '단지·동',
};

/**
 * 추천 아파트 표의 행 출처(Q4-B 완전 대체). GEO = 대표 주소 좌표에서 가까운 단지(거리 추천, 최대 3).
 * 매처 후보·같은 값 아파트·저장 거래 연결·224 중복 확인 결과로는 행을 만들지 않습니다(매처 후보·기존 연결은 GEO 행 근거 태그로만).
 */
export type CandidateOrigin = 'GEO' | 'SEARCH' | 'REGISTERED';

export const CANDIDATE_ORIGIN_LABELS: Readonly<Record<CandidateOrigin, string>> = {
  GEO: '거리 추천',
  SEARCH: '검색으로 고름',
  REGISTERED: '방금 등록',
};

/** 거리 추천 대표 주소 종류(JIBUN·ROAD). 모르는 값은 원래 이름 */
export const ADDRESS_KIND_LABELS: Readonly<Record<string, string>> = {
  JIBUN: '지번',
  ROAD: '도로명',
};

/** 표·필터에서 "동 없음"(결손 동 값 '') */
export const NO_DONG_LABEL = '동 없음';

/** 동 표시: '' → "동 없음", 그 밖은 원문 값 그대로 */
export function dongLabel(aptDong: string | null | undefined): string {
  const value = aptDong?.trim();
  return value ? value : NO_DONG_LABEL;
}
