/**
 * 매칭 검수·재연결 화면(ADMIN-FE-003)의 코드 → 라벨. 모르는 코드는 원래 값을 그대로 보여 줍니다(labelOf).
 * 경고는 "확인 필요" 표시일 뿐 확정 판정이 아닙니다. 결손을 특정 원인으로 단정하지 않습니다
 * (copy.test.ts 가 여기 라벨에도 금지어를 검사).
 */
export function labelOf(labels: Readonly<Record<string, string>>, code: string | null | undefined) {
  if (code === null || code === undefined || code === '') return '—';
  return labels[code] ?? code;
}

/** match-v2 이후 부분일치는 저장되지 않으므로 목록의 부분일치는 옛 match-v1 저장분뿐입니다. */
export const MATCH_METHOD_LABELS: Readonly<Record<string, string>> = {
  MANUAL_RULE: '수동 규칙',
  ROAD_ADDRESS: '도로명 주소',
  NAME: '이름 일치',
  NAME_PARTIAL: '부분일치(v1)',
};

/** 목록에서 먼저 확인할 방식(서버 정렬 1·2순위) */
export const PRIORITY_MATCH_METHODS: readonly string[] = ['NAME_PARTIAL', 'NAME'];

export const REVIEW_STATUS_LABELS: Readonly<Record<string, string>> = {
  UNREVIEWED: '미검수',
  CONFIRMED: '검수 완료',
  ON_HOLD: '보류',
  STALE: '재검토 필요',
};

export const WARNING_LABELS: Readonly<Record<string, string>> = {
  ADDRESS_MISMATCH: '주소 차이 확인 필요',
  BUILD_YEAR_GAP: '건축연도 차이 확인 필요',
  MULTIPLE_ROAD_CANDIDATES: '같은 주소 후보 여러 개 확인 필요',
};

/** 표 안 짧은 태그 */
export const WARNING_SHORT_LABELS: Readonly<Record<string, string>> = {
  ADDRESS_MISMATCH: '주소 차이',
  BUILD_YEAR_GAP: '연도 차이',
  MULTIPLE_ROAD_CANDIDATES: '같은 주소 후보 여러 개',
};

export const WARNING_DESCRIPTIONS: Readonly<Record<string, string>> = {
  ADDRESS_MISMATCH:
    '원문 도로명·법정동이 연결된 아파트 주소와 달라요. 표기 차이일 수도 있으니 원문과 아파트 정보를 함께 확인해 주세요.',
  BUILD_YEAR_GAP:
    '원문 건축연도와 아파트 준공연월이 3년 이상 차이 나요. 재건축·표기 차이일 수도 있으니 확인해 주세요.',
  MULTIPLE_ROAD_CANDIDATES:
    '같은 도로명 주소를 쓰는 단지가 2개 이상이에요. 아래 후보와 이름·단지코드·준공연월·세대수·위치를 비교해 주세요.',
};

export const RELINK_OPERATION_LABELS: Readonly<Record<string, string>> = {
  RULE_APPLY: '규칙 적용',
  RULE_UPDATE: '규칙 변경',
  RULE_RELEASE: '규칙 해제',
  REMATCH: '재판정',
  NAME_PARTIAL_CONVERSION: '부분일치 전환(운영)',
};

export const RELINK_TARGET_DESCRIPTIONS: Readonly<Record<string, string>> = {
  RULE_APPLY: '이 범위에 새 수동 규칙을 만들고 범위 안 저장 거래를 대상 아파트로 붙여요.',
  RULE_UPDATE: '지금 규칙의 대상 아파트를 바꾸고 범위 안 저장 거래를 새 대상으로 옮겨요.',
  RULE_RELEASE:
    '규칙을 지우고 규칙으로 붙은 거래를 원문으로 다시 판정해요. 후보가 없으면 미매칭(결손)으로 남아요.',
  REMATCH: '규칙은 그대로 두고 범위 안 저장 거래를 지금 매처로 원문에서 다시 판정해요.',
};

export const RELINK_STATUS_LABELS: Readonly<Record<string, string>> = {
  RUNNING: '실행 중',
  SUCCEEDED: '완료',
  PARTIAL: '일부 반영',
  FAILED: '실패',
};

export const RELINK_ITEM_RESULT_LABELS: Readonly<Record<string, string>> = {
  RELINKED: '옮김',
  DETACHED: '떼어냄(미매칭)',
  UNCHANGED: '그대로',
  SKIPPED_NO_SOURCE: '원문 없어 건너뜀',
};

/** 거래 결손 사유(ingest_gap.reason_code). 단지를 못 찾은 원인은 단정하지 않습니다. */
export const GAP_REASON_LABELS: Readonly<Record<string, string>> = {
  APARTMENT_NOT_FOUND: '단지를 찾지 못함',
  AMBIGUOUS_MATCH: '후보가 여럿이라 하나로 정하지 못함',
  REVIEW_REQUIRED: '부분일치 후보만 있음(관리자 확인 필요)',
  INVALID_FIELD: '필수 값 누락·형식 오류',
  PARSE_ERROR: '원문을 해석하지 못함',
};

/** 재시도 409 RELINK_TARGET_INVALID 의 data.cause */
export const TARGET_INVALID_CAUSE_LABELS: Readonly<Record<string, string>> = {
  RULE_DELETED: '이 재연결이 만든 규칙이 지워졌어요',
  RULE_TARGET_CHANGED: '규칙이 다른 아파트를 가리켜요',
  APARTMENT_NOT_FOUND: '대상 아파트가 없어요(병합·이관)',
};

export const SOURCE_AVAILABLE_LABELS = { true: '원문 있음', false: '원문 없음' } as const;

/** 연결 동·범위 표시: '' → "단지 전체" */
export function scopeLabel(aptDong: string | null | undefined): string {
  const value = aptDong?.trim();
  if (!value) return '단지 전체';
  return value.endsWith('동') ? value : `${value}동`;
}
