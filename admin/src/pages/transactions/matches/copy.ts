import type { RelinkChange } from '@/api/relinks';

import { scopeLabel } from './labels';

/**
 * 매칭 검수·재연결 화면 문구(ADMIN-FE-003).
 * - 경고·차이는 "확인 필요"로만 말하고 연결이 틀렸다고 확정하지 않습니다. 경고 수를 합산하지 않습니다.
 * - 표본 통계를 전수 결과처럼 쓰지 않고, 미매칭(결손)을 특정 원인으로 단정하지 않습니다.
 * copy.test.ts 가 여기 문구·labels.ts 라벨 모두에 FORBIDDEN_PATTERNS 를 검사합니다.
 */
export const LIST_COPY = {
  title: '매칭 검수·재매칭',
  description:
    '저장된 실거래가 맞는 단지에 붙어 있는지 원문과 비교해 검수하고, 필요하면 범위를 정해 재연결해요.',
  suspectTitle: '의심 연결 — 같은 주소 후보 여러 개',
  suspectDescription:
    '같은 도로명 주소를 쓰는 단지가 2개 이상인 연결이에요. 먼저 열어 후보와 비교해 주세요. 아래 전체 목록에도 다시 나와요.',
  suspectEmpty: '의심 연결 없음',
  suspectInMainList: '지금 아래 목록이 "같은 주소 후보 여러 개" 연결만 보여 줘요.',
  fullListTitle: '전체 연결',
  sortNote:
    '서버 우선순위 순서예요: 부분일치(v1) 거래가 있는 연결 → 이름 일치 거래가 있는 연결 → 그 밖, 같으면 거래 수가 많은 순.',
  warningScopeHint: '경고 필터는 시군구나 aptSeq와 함께 쓰면 빨라요.',
  emptyFiltered: '조건에 맞는 연결이 없어요',
  emptyAll: '검수할 저장 거래 연결이 없어요(aptSeq가 없는 옛 저장분은 나오지 않아요)',
  noPeriodFilter: '계약 기간 필터는 아직 없어요. 연결 상세의 저장 거래 표가 최근 계약일순이에요.',
} as const;

export const SOURCE_COPY = {
  missingCell: '원문 없음(원문 보관 전 저장분)',
  unreadableCell: '원문 표본을 읽지 못했어요',
  missingNoWarnings: '원문 표본이 없어 차이 경고를 계산하지 않았어요.',
  unreadable: '원문 표본을 읽지 못했어요. 차이 경고를 계산하지 않았어요.',
  rematchMayNotChange: '원문이 없는 거래는 재판정해도 바뀌지 않을 수 있어요.',
  allPresent: '모든 거래에 원문 있음',
} as const;

export function sourceMissingTag(count: number): string {
  return `원문 없는 거래 ${count}건`;
}

export const DETAIL_COPY = {
  title: '연결 상세',
  linkGone: '이 연결의 저장 거래가 더 이상 없어요(재연결·병합으로 바뀌었을 수 있어요)',
  otherLinks: '같은 aptSeq의 다른 연결',
  noOtherLinks: '같은 aptSeq의 다른 연결도 없어요.',
  warningNote:
    '경고는 확인이 필요하다는 표시예요. 차이만으로 연결이 틀렸다고 판단하지 않아요. 원문과 아파트 정보를 함께 확인해 주세요.',
  noWarnings: '서버가 계산한 차이 경고가 없어요.',
  noCandidates: '자동으로 찾은 다른 후보가 없어요. 표기 차이로 못 찾았을 수 있어요.',
  candidatesTitle: '같은 주소 다른 후보',
  candidateNote:
    '후보 쪽은 값만 나란히 보여 줘요(서버 경고는 지금 연결된 아파트에만 계산돼요). 이름·단지코드·준공연도·세대수·위치로 구분해 주세요.',
  moreCandidates: '나머지 후보(상세는 링크에서 확인)',
  transactionsTitle: '저장 거래',
  mixedDongNote:
    '단지 전체 연결이라 모든 동의 거래를 불러와요. 동 규칙이 있는 동의 거래가 함께 보일 수 있어 건수가 연결 거래 수보다 많을 수 있어요.',
} as const;

export function candidateGoneLabel(id: number): string {
  return `#${id} 없음(병합·이관)`;
}

export const REVIEW_COPY = {
  title: '검수',
  staleTitle: '재검토 필요',
  staleDescription: '확인 뒤 원문 추가·규칙 변경·매처 버전 변경이 있었어요. 다시 확인해 주세요.',
  previousReview: '이전 검수',
  holdNoteRequired: '보류 사유를 입력해 주세요',
  noteTooLong: '메모는 500자 이하로 입력해 주세요',
  chooseAction: '저장할 상태를 골라 주세요',
  saved: '검수 상태를 저장했어요',
  notFound: '이 연결의 거래가 없어졌어요. 목록을 다시 불러왔어요.',
  notePlaceholderHold: '보류 사유(필수). 예: 주소 확인 중',
  notePlaceholder: '메모(선택)',
  actionLabels: {
    CONFIRMED: '검수 완료',
    ON_HOLD: '보류',
    UNREVIEWED: '검수 취소',
  },
} as const;

export const RELINK_COPY = {
  title: '재연결',
  description:
    '범위(aptSeq 단지 전체/특정 동)와 목표를 고르고 미리보기로 변경 전후 건수를 확인한 뒤 실행해요.',
  fromUnmatched: '미매칭 실거래 화면에서 넘어왔어요(기존 저장 거래 변경 필요)',
  fromReview: '검수 화면에서 넘어왔어요. 범위(단지 전체/특정 동)를 직접 골라 주세요.',
  fromHistory: '재연결 이력에서 넘어왔어요.',
  prefilledScopeTag: '미매칭 화면에서 넘어온 범위',
  scopeNote:
    '범위는 aptSeq(+동) 안의 모든 저장 거래예요. 지금 어느 아파트에 연결돼 있는지와 상관없어요.',
  complexScopeNote:
    '단지 전체는 aptSeq의 모든 동 거래예요. 동 규칙이 있는 동은 그 동 규칙이 먼저 적용돼요.',
  dongScopeNote:
    '특정 동은 원문 동 값이 같은 거래만이에요. 동 값이 다르면 미리보기에서 0건으로 나와요.',
  chooseScope: '범위를 먼저 골라 주세요.',
  chooseTarget: '목표를 골라 주세요.',
  enterAptSeq: 'aptSeq를 입력해 주세요.',
  enterDong: '동을 입력해 주세요.',
  chooseApartment: '대상 아파트를 골라 주세요.',
  enterReason: '사유를 입력해 주세요.',
  rulesLoading: '규칙 목록을 불러오는 중이에요.',
  rulesLoadFailed: '규칙 목록을 불러오지 못해 목표를 고를 수 없어요.',
  typeMismatch: '고른 목표가 지금 범위의 규칙 상태와 맞지 않아요. 목표를 다시 골라 주세요.',
  ruleIdReplaced: (from: number, to: number) =>
    `넘어온 규칙 #${from} 대신 지금 범위의 살아 있는 규칙 #${to}을 써요.`,
  ruleNoPeriod: '규칙 작업은 (aptSeq, 동) 전체에 걸려 기간을 지정할 수 없어요.',
  periodNote: '비우면 전체 기간이에요. 계약 연월(YYYYMM)로 입력해요.',
  sameTargetAsRule: '지금 규칙과 같은 아파트예요',
  noActiveRule: '이 범위에 살아 있는 규칙이 없어요.',
  otherRulesTitle: '이 aptSeq의 다른 살아 있는 규칙',
  noRules: '이 aptSeq에 살아 있는 규칙이 없어요.',
  noLinks: '이 aptSeq로 연결된 저장 거래가 없어요.',
  linksLoadFailed: '연결된 저장 거래를 불러오지 못했어요. 비어 있는지 알 수 없어요.',
  rulesTableLoadFailed: '수동 규칙을 불러오지 못했어요. 규칙이 있는지 알 수 없어요.',
  quickPickTitle: '빠른 선택',
  registerNew: '새 단지 등록',
  noPreview: '미리보기를 먼저 해 주세요.',
  needRepreview: '입력이 바뀌었어요. 다시 미리보기해 주세요.',
  executedAlready:
    '이 미리보기로는 이미 실행했어요. 이어서 맞추려면 재시도하고, 새로 바꾸려면 다시 미리보기해 주세요.',
  previewIngestRunning:
    '적재 또는 다른 관리자 작업이 실행 중이라 지금은 실행할 수 없어요. 끝난 뒤 다시 미리보기해 주세요.',
  noop: '이 범위에 저장 거래·복구할 결손이 없어요. 동 값을 확인하거나 미매칭 화면에서 처리해 주세요.',
  outcomeUnknown:
    '결과를 확인하지 못했어요. 서버에서 실행됐을 수 있으니 이력에서 확인해 주세요. 다시 실행하려면 새로 미리보기해 주세요.',
  acknowledge: '변경 전후 건수를 확인했어요',
  confirm: '재연결 실행',
  applyConflict: '규칙 변경으로 바꾸기',
} as const;

export const RESULT_COPY = {
  partial: '일부만 반영된 채 멈췄어요. 재시도하면 멈춘 곳부터 이어서 맞춰요.',
  failed: '재연결이 끝나지 않았어요. 바뀐 것이 없어요.',
  failedAfterChanges:
    '재연결이 실패로 끝났어요. 실패 전에 반영된 단계가 있을 수 있어요. 아래 단계·건수를 확인해 주세요.',
  unknownStatus: '상태를 확인하지 못했어요. 이력에서 확인해 주세요.',
  retry: '재시도',
  retryTargetInvalidSuffix: '이력은 실패로 끝났어요. 새로 미리보기해 주세요.',
  cumulativeNote: '건수는 지금까지 시도를 모두 더한 값이에요.',
} as const;

export function resultSuccessTitle(historyId: number): string {
  return `재연결했어요 (이력 #${historyId})`;
}

export function skippedNoSourceCopy(count: number): string {
  return `원문이 없어 ${count}건은 바꾸지 않았어요. 원문 재수집 뒤 재판정하세요.`;
}

/** 실행 결과(해제): 남은 결손 안내 */
export function releaseRemainingCopy(remaining: number): string {
  return `${remaining}건은 다른 후보가 없어 미매칭(결손)으로 남아 일반 조회에서 빠졌어요.`;
}

/** 실행 결과(해제): 결손 복구 단계가 끝나기 전이라 남을 결손이 아직 정해지지 않음 */
export function releasePendingCopy(ruleDetached: number): string {
  return `규칙 해제로 ${ruleDetached}건을 떼어냈어요. 결손 복구 단계가 끝나지 않아 다른 후보로 다시 붙을 거래와 미매칭(결손)으로 남을 거래가 아직 정해지지 않았어요.`;
}

/** 미리보기 409 MATCH_RULE_CONFLICT 안내 */
export function ruleConflictCopy(ruleId: number | null, apartmentId: number | null): string {
  const target = apartmentId !== null ? `#${apartmentId}으로 가는 ` : '';
  const rule = ruleId !== null ? `규칙 #${ruleId}` : '규칙';
  return `같은 범위에 ${target}${rule}이 있어요. 규칙 변경으로 바꿀 수 있어요.`;
}

/** 단지 전체 범위에서 동 규칙 우선 안내: "101동은 동 규칙 #18 → #3382가 먼저 적용돼요" */
export function dongRulePrecedenceCopy(aptDong: string, ruleId: number, apartmentId: number) {
  return `${scopeLabel(aptDong)}은 동 규칙 #${ruleId} → #${apartmentId}가 먼저 적용돼요`;
}

export function previewTitle(aptSeq: string, aptDong: string): string {
  return `미리보기 — ${aptSeq} · ${scopeLabel(aptDong)}의 모든 저장 거래`;
}

/** 미리보기(해제) 요약 */
export function releasePreviewCopy(input: {
  ruleId: number | null;
  ruleDetachCount: number;
  changes: readonly RelinkChange[];
  detachCount: number;
}): string {
  const rule = input.ruleId !== null ? `규칙 #${input.ruleId}` : '규칙';
  const moved = input.changes.reduce((sum, change) => sum + change.count, 0);
  const targets = [...new Set(input.changes.map((change) => `#${change.toApartmentId}`))].join(
    ', ',
  );
  const parts = [`${rule}로 붙은 ${input.ruleDetachCount}건을 떼어내요.`];
  if (moved > 0) parts.push(`${moved}건은 다른 후보(${targets})로 다시 붙고,`);
  if (input.detachCount > 0)
    parts.push(
      `${input.detachCount}건은 후보가 없어 미매칭(결손)으로 남아 단지 상세·지도·최근 거래 등 일반 조회에서 빠져요.`,
    );
  else if (moved > 0) parts.push('미매칭(결손)으로 남는 거래는 없어요.');
  return parts.join(' ');
}

export const HISTORY_COPY = {
  listTitle: '재연결 이력',
  listDescription:
    '재연결 실행 기록이에요. 범위·목표·사유·요청자·결과를 확인하고 미완료 이력은 재시도할 수 있어요.',
  detailTitle: '재연결 이력 상세',
  empty: '재연결 이력이 없어요',
  notFound: '이력을 찾을 수 없어요',
  allPeriod: '전체 기간',
  conversionScope: '부분일치 저장 거래 전체',
  detachedItem: '떼어냄',
  itemsTitle: '항목',
} as const;

/** 문구 금지어(정규식). copy.test.ts 가 모든 문구·라벨에 적용 */
export const FORBIDDEN_PATTERNS: readonly RegExp[] = [
  /오매칭/,
  /미등재/,
  /등재되지 않/,
  /K-apt에 없/,
  /전수/,
  /잘못 (연결|붙)/,
];
