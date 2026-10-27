/**
 * 미매칭 실거래 화면(ADMIN-FE-002)의 코드 → 라벨. 모르는 코드는 원래 값을 그대로 보여 줍니다(227 labelOf).
 * 결손을 특정 원인으로 단정하지 않습니다(copy.test.ts 가 여기 라벨에도 금지어를 검사).
 * 경고 라벨·설명(WARNING_*)과 범위 표시(scopeLabel)는 227 labels.ts 를, matchedBy 라벨은 224 copy.ts 를 그대로 씁니다.
 */
export { labelOf, scopeLabel } from '@/pages/transactions/matches/labels';
export {
  WARNING_DESCRIPTIONS,
  WARNING_LABELS,
  WARNING_SHORT_LABELS,
} from '@/pages/transactions/matches/labels';
export { KAPT_LOAD_FAILURE_REASON_LABELS, MATCHED_BY_LABELS } from '@/pages/apartments/copy';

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

/** 409 ADMIN_TRANSACTION_RECOLLECT_REJECTED 의 data.cause */
export const RECOLLECT_REJECTED_CAUSE_LABELS: Readonly<Record<string, string>> = {
  RUN_KEY_EXHAUSTED: '오늘 실행 키를 다 썼어요. 내일 다시 시도해 주세요.',
  LAUNCH_REJECTED:
    '적재 Job 등록이 거절됐어요. 잠시 뒤 다시 시도하거나 적재 담당자에게 알려 주세요.',
};

/** 비교 카드의 후보 출처. SAME_KEY = 매칭 기준 값(도로명 주소 또는 법정동·단지명)이 원문과 같은 아파트 */
export type CandidateOrigin =
  'MATCHER' | 'SAME_KEY' | 'STORED' | 'DUPLICATE' | 'SEARCH' | 'REGISTERED';

export const CANDIDATE_ORIGIN_LABELS: Readonly<Record<CandidateOrigin, string>> = {
  MATCHER: '매처 후보',
  SAME_KEY: '같은 값 아파트',
  STORED: '이 aptSeq 저장 거래 연결',
  DUPLICATE: '주소·이름으로 찾은 단지',
  SEARCH: '검색으로 고름',
  REGISTERED: '방금 등록',
};

/** 표·필터에서 "동 없음"(결손 동 값 '') */
export const NO_DONG_LABEL = '동 없음';

/** 동 표시: '' → "동 없음", 그 밖은 원문 값 그대로 */
export function dongLabel(aptDong: string | null | undefined): string {
  const value = aptDong?.trim();
  return value ? value : NO_DONG_LABEL;
}
