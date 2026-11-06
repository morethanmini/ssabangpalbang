import { formatNumber } from '@/utils/format';

import { scopeLabel } from './labels';

/**
 * 미매칭 실거래 화면 문구(ADMIN-FE-002).
 * - 후보를 못 찾은 묶음을 K-apt 등록 여부로 단정하지 않습니다. "미등재 의심"은 224 중복 확인으로도 못 찾았을 때만 쓰고,
 *   항상 "K-apt 등록 여부는 확정할 수 없어요"를 함께 씁니다.
 * - 경고는 "확인 필요" 표시입니다. 판정·경고별 전체 합계와 표본 통계를 전체 결과처럼 쓰지 않습니다.
 * - 거리 추천은 "거리 추천" + 근거만 씁니다. 확률·% 일치 같은 확률 표기를 쓰지 않습니다(geo-candidate-recommend).
 * copy.test.ts 가 여기 문구·labels.ts 라벨 모두에 FORBIDDEN_PATTERNS 를 검사합니다.
 */
export const FORBIDDEN_PATTERNS: readonly RegExp[] = [
  /미등재(?! 의심)/,
  /K-apt에 없/,
  /등재되지 않/,
  /오매칭/,
  /전수/,
  /잘못 (연결|붙)/,
  /확률/,
  /%\s*(일치|가능)/,
];

/** "미등재 의심"은 이 문장과 항상 함께 씁니다 */
export const NOT_CONFIRMABLE = 'K-apt 등록 여부는 확정할 수 없어요';

export const LIST_COPY = {
  title: '미매칭 실거래',
  emptyAll: '미매칭(결손) 실거래 묶음이 없어요. aptSeq가 없는 결손은 묶음에 나오지 않아요.',
  emptyFiltered: '조건에 맞는 묶음이 없어요',
  exclusionsButton: '제외 목록',
} as const;

export const WORKSPACE_COPY = {
  backToList: '목록으로',
  linkReview: '검수 화면에서 저장 거래 보기',
  noGaps: '이 aptSeq에 남은 미매칭 거래가 없어요(연결·제외로 처리됐을 수 있어요)',
  invalidAptSeq: 'aptSeq 형식이 맞지 않아요(1~20자)',
  filterUnsupported: '서버가 aptSeq 필터를 지원하지 않아요',
  retry: '다시 불러오기',
  rulesTitle: '이 aptSeq의 연결 규칙',
  rulesEmpty: '살아 있는 연결 규칙이 없어요',
  rulesError: '규칙을 불러오지 못해 연결 패널을 쓸 수 없어요.',
} as const;

/** 응답 묶음 aptSeq 가 화면 aptSeq 와 다를 때(서버가 필터를 무시) 설명 */
export function filterUnsupportedDetail(aptSeq: string, received: string): string {
  return `${aptSeq}를 요청했는데 ${received} 묶음이 왔어요. 다른 단지 요약으로 연결·제외하지 않도록 이 화면을 열지 않았어요. 백엔드를 aptSeq 필터가 있는 버전으로 올린 뒤 다시 불러와 주세요.`;
}

export function nameWithMore(names: readonly string[]): string {
  if (names.length === 0) return '—';
  return names.length === 1 ? names[0] : `${names[0]} 외 ${names.length - 1}`;
}

export function ruleStateTag(pending: number): string {
  return `규칙 있음 · 남은 결손 ${formatNumber(pending)}`;
}

export function storedTag(count: number): string {
  return `저장 거래 ${formatNumber(count)}건`;
}

export function reviewRequiredTag(count: number): string {
  return `부분일치 확인 필요 ${formatNumber(count)}`;
}

export function noDongTag(count: number): string {
  return `동 정보 없음 ${formatNumber(count)}`;
}

export const STATE_TAG_COPY = {
  untouched: '미처리',
  splitSuspect: '분할 의심',
  noJibunYear: '지번·준공연도 없음',
} as const;

/** 판정(서로 다른 제목·색·설명) */

export function kaptLoadFailedInline(): string {
  return '이 묶음은 K-apt 수집 실패 단지와 같아요. 새 단지 등록 대신 아파트 동기화 재실행을 요청해 주세요.';
}

export const COMPARE_COPY = {
  title: '연결할 단지 찾기',
  currentTitle: '현재 아파트',
  candidatesTitle: '추천 아파트',
  currentTag: '현재',
  sourceTag: '국토부',
  noCandidates: '추천할 아파트가 없어요. 아래에서 다른 단지를 찾거나 새로 등록해 주세요.',
  distanceColumn: '거리',
  evidenceColumn: '근거',
  searchTitle: '다른 단지 찾기',
  registerNew: '새 단지 등록',
  chooseTarget: '이 단지로',
  chosenTarget: '연결 대상',
  registeredMissing: (id: number) => `등록한 단지 #${id}를 찾을 수 없어요`,
  candidateGone: (id: number) => `#${id} 없음(병합·이관으로 사라졌을 수 있어요)`,
} as const;

/** 거리 추천(대표 주소 좌표 ↔ 같은 법정동 단지 거리). 확률·등급 표기 없이 근거만 */
export const RECOMMEND_COPY = {
  caption:
    '거리 추천: 대표 주소 위치에서 같은 법정동 단지를 가까운 순으로 최대 3개 보여 줘요. 거리로 고른 후보예요. 같은 단지인지 원문과 비교해 주세요.',
  loading: '거리 추천을 불러오고 있어요',
  geocoding: '대표 주소로 위치를 찾고 있어요',
  notGeocoded: '아직 대표 주소 위치를 찾지 않았어요.',
  notFound: '대표 주소로 위치를 찾지 못했어요',
  noAddress: '원문에 지번·도로명 주소가 없어 거리를 계산할 수 없어요',
  skippedNoApartment: '대표 주소 법정동에 등록된 단지가 없어 위치를 찾지 않았어요',
  noApartmentInLegalDong: '대표 주소 법정동에 등록된 단지가 없어요',
  unavailable: '위치 조회(카카오)를 지금 쓸 수 없어요. 잠시 뒤 다시 시도해 주세요.',
  unsupported: '이 서버는 거리 추천을 지원하지 않아요',
  loadFailed: '거리 추천을 불러오지 못했어요',
  stale: '대표 주소를 계산한 뒤 원문이 바뀌었어요. 주소로 다시 찾으면 지금 원문 기준으로 바뀌어요.',
  searchHint: "아래 '다른 단지 찾기'에서 검색해 단지를 고르거나 새로 등록해 주세요.",
  retry: '다시 시도',
  reload: '다시 불러오기',
  forceRefresh: '주소로 다시 찾기',
  noRepresentative: '대표 주소: 원문 없음',
  tied: '거리 같음',
  matcherCandidate: '매처 후보',
  removedRule: '전에 지운 연결',
} as const;

/** "대표 주소(지번): 서울특별시 노원구 중계동 502-1 · 542건 중 380건" */
export function representativeAddressCopy(
  kindLabel: string,
  address: string,
  count: number | null,
  total: number,
): string {
  const head = `대표 주소(${kindLabel}): ${address}`;
  return count === null ? head : `${head} · ${formatNumber(total)}건 중 ${formatNumber(count)}건`;
}

export function kakaoBuildingNameCopy(name: string): string {
  return `(참고) 카카오 건물명: ${name}`;
}

export function noneWithinRadiusCopy(maxMeters: number, nearestMeters: number | null): string {
  const head = `대표 주소에서 ${formatNumber(maxMeters)}m 안에 단지가 없어요`;
  return nearestMeters === null
    ? head
    : `${head}(가장 가까운 단지 ${formatNumber(nearestMeters)}m)`;
}

export function geocodeFailedCopy(errorCode: string | null, attemptCount: number | null): string {
  const detail = [errorCode, attemptCount ? `${formatNumber(attemptCount)}회 시도` : null]
    .filter(Boolean)
    .join(' · ');
  return detail
    ? `대표 주소 위치를 찾다가 실패했어요(${detail})`
    : '대표 주소 위치를 찾다가 실패했어요';
}

export function hiddenTiedCopy(count: number): string {
  return `3번째 후보와 거리가 같은 단지 ${formatNumber(count)}개는 표에 없어요. 검색해서 함께 비교해 주세요.`;
}

export function unknownRecommendationCopy(value: string): string {
  return `거리 추천 결과를 표시할 수 없어요(${value})`;
}

/** 근거 태그 */
export function distanceTag(meters: number): string {
  return `${formatNumber(meters)}m`;
}

/** "동 2xx 117/117건" = 숫자 동 117건 중 앞자리가 단지 번호 2와 같은 건수 */
export function dongSeriesTag(
  complexNumber: number,
  matched: number,
  numericTotal: number,
): string {
  return `동 ${complexNumber}xx ${formatNumber(matched)}/${formatNumber(numericTotal)}건`;
}

export function buildYearDiffTag(diff: number): string {
  return `준공 차 ${formatNumber(diff)}년`;
}

export function linkedCountTag(count: number): string {
  return `이 aptSeq 연결 ${formatNumber(count)}건`;
}

export const LINK_COPY = {
  title: '연결 규칙 적용',
  description:
    '범위와 대상 아파트를 고른 뒤 영향을 미리 보고 적용해요. 적용하면 규칙을 저장하고 범위 안 미매칭 결손을 바로 다시 처리해요. 이후 수집도 이 규칙을 따라요.',
  scopeLabel: '적용 범위',
  scopeComplex: '단지 전체',
  scopeDong: '특정 동',
  scopeRequired: '적용 범위를 골라 주세요',
  dongRequired: "동을 입력해 주세요(단지 전체로 하려면 '단지 전체'를 고르세요)",
  dongTooLong: '동은 30자 이하로 입력해 주세요',
  dongPlaceholder: '동 고르기 또는 입력(예: 101)',
  targetLabel: '대상 아파트',
  targetRequired: '대상 아파트를 골라 주세요(추천 아파트 표·검색·새 단지 등록)',
  preview: '영향 미리보기',
  rePreview: '다시 미리보기',
  previewStale: '미리보기 뒤 범위나 대상이 바뀌었어요. 다시 미리보기 해 주세요.',
  previewNeeded: '먼저 영향 미리보기를 해 주세요.',
  apply: '규칙 적용·결손 재처리',
  acknowledge: '영향 건수를 확인했어요',
  applying: '규칙을 저장하고 결손을 다시 처리하고 있어요',
  previewTitle: '영향 미리보기',
  nothingToCover: '이 동으로 연결할 미매칭 거래가 없어요. 동 값을 확인하거나 단지 전체를 고르세요.',
  zeroComplex: '지금 다시 처리될 결손이 없어요. 규칙은 이후 수집에 적용돼요',
  splitWarning:
    '이 aptSeq는 후보나 저장 거래가 여러 단지에 걸쳐 있어요. 먼저 분할 단지 병합을 검토해 주세요',
  mergeLink: '분할 단지 병합 화면',
  toRelink: '재연결 화면으로',
  toRelinkUpdate: '재연결 화면에서 규칙 변경',
} as const;

export function previewCountsText(covered: number, notCovered: number, existing: number): string {
  return `다시 연결을 시도할 결손 ${formatNumber(covered)}건 · 이 규칙으로 덮이지 않는 결손 ${formatNumber(notCovered)}건(다른 동·동 없음·원문 값 오류·제외 범위·다른 동 규칙 우선) · 다른 아파트로 저장된 거래 ${formatNumber(existing)}건`;
}

export function existingAffectedCopy(count: number): string {
  return `이 범위에는 다른 아파트로 저장된 거래 ${formatNumber(count)}건이 있어 이 화면에서는 적용할 수 없어요. 재연결 화면에서 저장 거래와 함께 옮겨 주세요.`;
}

export function otherRuleCopy(ruleId: number, apartmentId: number): string {
  return `같은 범위에 #${apartmentId}로 가는 규칙 #${ruleId}이 있어요. 규칙 변경은 재연결 화면에서 해요.`;
}

export function sameRuleCopy(ruleId: number): string {
  return `같은 규칙 #${ruleId}이 있어요. 적용하면 남은 결손만 다시 처리해요.`;
}

export function untouchedNotice(storedCount: number | null): string {
  return storedCount === null
    ? '이 화면에서는 저장 거래를 바꾸지 않았어요.'
    : `이 화면에서는 저장 거래 ${formatNumber(storedCount)}건을 바꾸지 않았어요.`;
}

export function untouchedLinkCopy(apartmentId: number, count: number): string {
  return `이 aptSeq로 #${apartmentId}에 저장된 거래 ${formatNumber(count)}건은 바뀌지 않았어요.`;
}

export function targetGoneCopy(apartmentId: number | string): string {
  return `대상 아파트 #${apartmentId}를 찾을 수 없어요(병합·이관). 대상을 다시 골라 주세요.`;
}

export const RESULT_COPY = {
  title: '적용 결과',
  retry: '다시 처리',
  showRemaining: '남은 결손 보기',
  unknown: '결과를 확인하지 못했어요. 규칙이 저장됐을 수 있어 규칙·결손을 다시 불러왔어요.',
  unknownRuleFound:
    '같은 범위·같은 대상 규칙이 보여요. 규칙은 저장됐어요. "다시 처리"로 남은 결손을 다시 처리할 수 있어요.',
  unknownRuleMissing:
    '같은 범위·같은 대상 규칙이 아직 보이지 않아요. 잠시 뒤 새로고침하거나 다시 미리보기 해 주세요.',
  existingAfter: '그 사이 저장 거래가 생겨 적용하지 않았어요',
  conflictAfter: '그 사이 같은 범위에 다른 아파트 규칙이 생겨 적용하지 않았어요',
  labels: {
    targeted: '대상',
    resolved: '연결됨',
    stillFailed: '여전히 실패',
    skipped: '건너뜀',
    failedWithError: '오류',
    excluded: '제외됨',
  },
} as const;

export function successTitle(ruleId: number, created: boolean, resolved: number, excluded: number) {
  const head = created ? `규칙 #${ruleId}을 만들고` : `같은 규칙 #${ruleId}으로`;
  if (excluded > 0)
    return `${head} 결손 ${formatNumber(resolved)}건을 연결했어요(제외 규칙에 걸린 ${formatNumber(excluded)}건은 제외됐어요)`;
  return `${head} 결손 ${formatNumber(resolved)}건을 모두 연결했어요`;
}

export function partialTitle(resolved: number, stillFailed: number): string {
  return stillFailed > 0
    ? `${formatNumber(resolved)}건 연결, ${formatNumber(stillFailed)}건은 다시 매칭에 실패해 미매칭으로 남았어요`
    : `${formatNumber(resolved)}건 연결, 처리하지 못한 결손이 미매칭으로 남았어요`;
}

export function failedTitle(ruleId: number, failedWithError: number): string {
  return `규칙 #${ruleId}은 저장됐지만 결손 재처리가 중단됐어요(오류 ${formatNumber(failedWithError)}건). 다음 정기 적재가 처리하거나 '다시 처리'를 눌러 주세요.`;
}

export function skippedTitle(ruleId: number, created: boolean): string {
  return created
    ? `규칙 #${ruleId}을 만들었어요. 지금 다시 처리할 결손은 없었어요(이후 수집에 적용돼요)`
    : `같은 규칙 #${ruleId}이 이미 있고 다시 처리할 결손이 없었어요`;
}

export function skippedSourceCopy(count: number): string {
  return `원문을 읽지 못해 ${formatNumber(count)}건을 건너뛰었어요`;
}

export function errorCountCopy(count: number): string {
  return `처리 중 오류가 난 결손 ${formatNumber(count)}건이 미매칭으로 남았어요`;
}

export const RULES_COPY = {
  delete: '규칙 삭제',
  deleteConfirmTitle: '규칙을 지울까요?',
  alreadyDeleted: '이미 지운 규칙이에요',
  deleted: '규칙을 지웠어요',
  notFound: '규칙을 찾을 수 없어요. 규칙 목록을 다시 불러왔어요.',
} as const;

export function deleteConfirmCopy(apartmentId: number): string {
  return `규칙을 지워요. 지운 규칙은 이 범위 거래를 #${apartmentId}에 자동 연결하지 않는 표시로 남아요.`;
}

/** 삭제 미리보기 뒤 그 사이 붙은 거래가 삭제로 떼어졌을 때 */
export function detachedAfterDeleteCopy(ruleId: number, count: number): string {
  return `규칙 #${ruleId}을 지웠어요. 그 사이 이 규칙으로 붙은 저장 거래 ${formatNumber(count)}건이 단지에서 떼어져 미매칭으로 돌아갔어요(결손 목록에 다시 나와요). 검수 화면에서 이 aptSeq 저장 거래를 확인해 주세요.`;
}

export function attachedCopy(count: number): string {
  return `저장 거래 ${formatNumber(count)}건이 이 규칙으로 붙어 있어 재연결 화면에서 해제해야 해요.`;
}

export const EXCLUSION_COPY = {
  transactionTitle: '이 거래 제외',
  complexTitle: '단지·동 제외',
  reasonLabel: '제외 사유',
  reasonRequired: '제외 사유를 입력해 주세요',
  reasonTooLong: '제외 사유는 500자 이하로 입력해 주세요',
  reasonPlaceholder: '예: 계약일 오기 신고, 아파트가 아닌 거래',
  scopeRequired: '제외 범위를 골라 주세요',
  confirm: '제외',
  acknowledge: '제외 범위와 사유를 확인했어요',
  common:
    '이후 수집·재처리에서도 저장·결손 없이 건수만 세요. 원문은 보관되고 해제하면 다시 처리돼요.',
  gapGone: '이미 처리됐거나 없는 결손이에요. 결손 목록을 다시 불러왔어요.',
  transactionExisting: '같은 거래 키로 저장된 거래가 있어 제외할 수 없어요',
  listTitle: '제외 규칙 목록',
  listDescription:
    '제외 규칙과 지금 제외된 결손 수예요. 해제하면 제외된 결손을 미매칭으로 되돌리고 바로 다시 처리해요.',
  listEmpty: '제외 규칙이 없어요',
  includeDeleted: '해제한 규칙도 보기',
  aptSeqFilter: 'aptSeq로 거르기(화면에서 거름)',
  release: '해제',
  releaseTitle: '제외 규칙을 해제할까요?',
  releaseAlready: '이미 해제된 규칙이에요',
  releaseNotFound: '제외 규칙을 찾을 수 없어요. 목록을 다시 불러왔어요.',
  rawNote: 'aptSeq로 거르면 거래 키가 aptSeq로 시작하지 않는 거래 제외(RAW:)는 보이지 않아요.',
} as const;

export function complexExclusionConfirm(scopeText: string, count: number): string {
  return `이 범위의 미매칭 거래(${scopeText} ${formatNumber(count)}건)를 제외해요. ${EXCLUSION_COPY.common}`;
}

export function exclusionCreatedCopy(exclusionId: number, ignored: number): string {
  return `제외 규칙 #${exclusionId} · 결손 ${formatNumber(ignored)}건 제외`;
}

export function exclusionExistsCopy(exclusionId: number, transaction: boolean): string {
  return `같은 ${transaction ? '거래' : '범위'} 제외 규칙 #${exclusionId}이 이미 있어요(사유는 처음 값 유지)`;
}

export function complexExistingCopy(count: number | null): string {
  return count === null
    ? '이 범위에 이미 저장된 거래가 있어 제외할 수 없어요. 재연결 화면에서 먼저 옮겨 주세요.'
    : `이 범위에 이미 저장된 거래 ${formatNumber(count)}건이 있어 제외할 수 없어요. 재연결 화면에서 먼저 옮겨 주세요.`;
}

export function releaseConfirmCopy(ignored: number): string {
  return `제외된 결손 ${formatNumber(ignored)}건을 미매칭으로 되돌리고, 범위 안 보관 원문으로 결손을 다시 만든 뒤 바로 다시 처리해요. 원문 보관 전 거래는 돌아오지 않을 수 있어요.`;
}

/** 해제 결과 제목. 재처리 중단·여전히 실패가 있으면 성공 문구를 쓰지 않습니다 */
export function releaseTitle(
  exclusionId: number,
  reprocess: { status: string; stillFailed: number; failedWithError: number },
): string {
  if (reprocess.status === 'FAILED')
    return `제외 규칙 #${exclusionId}은 해제됐지만 결손 재처리가 중단됐어요(오류 ${formatNumber(reprocess.failedWithError)}건). 다음 정기 적재가 처리해요.`;
  if (reprocess.stillFailed > 0)
    return `제외 규칙 #${exclusionId}을 해제했어요. 되돌린 결손 중 ${formatNumber(reprocess.stillFailed)}건은 다시 매칭에 실패해 미매칭으로 남았어요`;
  if (reprocess.failedWithError > 0)
    return `제외 규칙 #${exclusionId}을 해제했어요. ${errorCountCopy(reprocess.failedWithError)}`;
  return `제외 규칙 #${exclusionId}을 해제했어요`;
}

export function releaseResultCopy(input: {
  reopenedGaps: number;
  recreatedFromSource: number;
  targeted: number;
  resolved: number;
  stillFailed: number;
}): string {
  return `되돌림 ${formatNumber(input.reopenedGaps)} · 원문으로 다시 만듦 ${formatNumber(input.recreatedFromSource)} · 재처리 결과(대상 ${formatNumber(input.targeted)}·해결 ${formatNumber(input.resolved)}·여전히 실패 ${formatNumber(input.stillFailed)})`;
}

export const SOURCE_COPY = {
  view: '원문 보기',
  title: '원문',
  unavailable: '보관된 원문이 없어요(원문 보관 배포 전 결손). 목록의 값은 결손 기록 값이에요.',
  stored: (id: number, apartmentId: number) => `이 키로 저장된 거래 #${id}(아파트 #${apartmentId})`,
  kept: (count: number) => `보관됨 ${count}`,
  notKept: '미보관',
} as const;

export function scopeText(aptDong: string): string {
  return scopeLabel(aptDong);
}
