import { formatNumber } from '@/utils/format';

import { scopeLabel } from './labels';

/**
 * 미매칭 실거래 화면 문구(ADMIN-FE-002).
 * - 후보를 못 찾은 묶음을 K-apt 등록 여부로 단정하지 않습니다. "미등재 의심"은 224 중복 확인으로도 못 찾았을 때만 쓰고,
 *   항상 "K-apt 등록 여부는 확정할 수 없어요"를 함께 씁니다.
 * - 경고는 "확인 필요" 표시입니다. 판정·경고별 전체 합계와 표본 통계를 전체 결과처럼 쓰지 않습니다.
 * copy.test.ts 가 여기 문구·labels.ts 라벨 모두에 FORBIDDEN_PATTERNS 를 검사합니다.
 */
export const FORBIDDEN_PATTERNS: readonly RegExp[] = [
  /미등재(?! 의심)/,
  /K-apt에 없/,
  /등재되지 않/,
  /오매칭/,
  /전수/,
  /잘못 (연결|붙)/,
];

/** "미등재 의심"은 이 문장과 항상 함께 씁니다 */
export const NOT_CONFIRMABLE = 'K-apt 등록 여부는 확정할 수 없어요';

export const LIST_COPY = {
  title: '미매칭 실거래',
  description:
    '단지에 연결하지 못한 실거래(결손)를 aptSeq 단위로 모았어요. 원문과 후보 단지를 비교한 뒤 범위를 골라 연결 규칙을 적용하거나 제외해요.',
  reviewTitle: '부분일치 확인 필요',
  reviewDescription:
    '단지명이 일부만 같은 후보가 있어 자동 연결하지 않은 묶음이에요. 후보가 이미 있어 확인만 하면 처리돼요. 이 구역의 건수·동·기간은 부분일치 결손만 센 값이고, 아래 전체 목록에도 다시 나와요.',
  reviewEmpty: '확인 필요 묶음 없음',
  fullListTitle: '전체 묶음',
  sortNote: '서버 우선순위 순서예요: 미매칭 건수가 많은 순, 같으면 aptSeq 순.',
  reasonFilterNote: '사유 필터 적용 중: 건수·동·기간은 이 사유 결손만 센 값이에요',
  noSearchNote: '정렬 바꾸기·계약 기간·단지명 검색은 아직 없어요(시군구·사유로만 걸러요).',
  emptyAll: '미매칭(결손) 실거래 묶음이 없어요. aptSeq가 없는 결손은 묶음에 나오지 않아요.',
  emptyFiltered: '조건에 맞는 묶음이 없어요',
  exclusionsButton: '제외 목록',
  reviewButton: '매칭 검수',
} as const;

export const WORKSPACE_COPY = {
  backToList: '목록으로',
  linkReview: '검수 화면에서 저장 거래 보기',
  recollect: '원문 재수집',
  excludeComplex: '단지·동 제외',
  noGaps: '이 aptSeq에 남은 미매칭 거래가 없어요(연결·제외로 처리됐을 수 있어요)',
  invalidAptSeq: 'aptSeq 형식이 맞지 않아요(1~20자)',
  filterUnsupported: '서버가 aptSeq 필터를 지원하지 않아요',
  retry: '다시 불러오기',
  summaryTitle: '묶음 요약',
  findingsTitle: '판정',
  noFindings: '따로 표시할 판정이 없어요. 원문과 후보를 비교해 주세요.',
  rulesTitle: '이 aptSeq의 연결 규칙',
  rulesEmpty: '살아 있는 연결 규칙이 없어요',
  rulesError: '규칙을 불러오지 못해 연결 패널을 쓸 수 없어요.',
  exclusionsTitle: '이 aptSeq의 제외 규칙',
  exclusionsEmpty: '살아 있는 제외 규칙이 없어요',
  exclusionsNote:
    '거래 키가 aptSeq로 시작하지 않는 거래 제외(RAW:)는 여기 나오지 않아요. 제외 목록 화면에서 확인해 주세요.',
  gapsTitle: '결손 목록',
  noDongFilterNote:
    '"동 없음" 결손만 거르는 필터는 아직 없어요(동 필터를 비우면 모든 동이 나와요).',
} as const;

/** 응답 묶음 aptSeq 가 화면 aptSeq 와 다를 때(서버가 필터를 무시) 설명 */
export function filterUnsupportedDetail(aptSeq: string, received: string): string {
  return `${aptSeq}를 요청했는데 ${received} 묶음이 왔어요. 다른 단지 요약으로 연결·제외하지 않도록 이 화면을 열지 않았어요. 백엔드를 aptSeq 필터가 있는 버전으로 올린 뒤 다시 불러와 주세요.`;
}

export function summarySourceText(total: number): string {
  return `서버 집계 기준 미매칭 ${formatNumber(total)}건`;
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
  noJibunYear: '지번·건축연도 없음',
} as const;

/** 판정(서로 다른 제목·색·설명) */
export const FINDING_COPY = {
  reviewRequired: {
    title: '부분일치 확인 필요',
    description:
      '단지명이 일부만 같은 후보가 있어 자동 연결하지 않았어요. 원문과 후보를 비교해 주세요.',
  },
  ambiguous: {
    title: '후보 여러 개',
    description: '하나로 정하지 못했어요. 후보마다 원문과 비교해 대상을 골라 주세요.',
  },
  notFound: {
    title: '기존 단지를 찾지 못함',
    description:
      '매처가 도로명·단지명으로 기존 단지를 찾지 못했어요. 표기 차이일 수 있어 주소·이름으로 한 번 더 확인해요.',
  },
  invalid: {
    title: '원문 값 오류',
    description:
      '필수 항목이 비었거나 형식이 달라 연결 규칙으로도 다시 처리되지 않아요. 제외하거나 원문을 재수집해 주세요.',
  },
  kaptLoadFailed: {
    title: 'K-apt 수집 실패 단지와 같아요',
    description:
      'K-apt 단지목록에는 있지만 기본정보·좌표 수집에 실패했어요. 수동 등록 대신 아파트 동기화 재실행이 필요해요.',
  },
  notListedSuspect: {
    title: `미등재 의심 — ${NOT_CONFIRMABLE}`,
    description: `같은 시군구에서 주소·이름으로도 기존 단지를 찾지 못했어요. ${NOT_CONFIRMABLE}(표기 차이일 수 있어요).`,
  },
  duplicateSuspected: {
    title: '표기가 다른 기존 단지 후보가 있어요',
    description:
      '주소·이름으로 찾은 기존 단지예요. 아래 비교 카드에서 원문과 비교해 같은 단지면 대상으로 고르세요.',
  },
  duplicateUncheckable: {
    title: '원문 주소가 없어 기존 단지 확인을 못 했어요',
    description:
      '대표 법정동코드나 도로명·지번이 없어 주소·이름 중복 확인을 하지 않았어요. 검색으로 기존 단지를 찾아 주세요.',
  },
  duplicateFailed: {
    title: '기존 단지 확인에 실패했어요',
    description: '다른 영역은 그대로 쓸 수 있어요. 다시 시도해 주세요.',
  },
  sourceMissing: {
    title: '원문 미보관',
    description:
      '원문 보관 배포 전 결손이라 지번·건축연도가 없어 연도 차이 경고를 계산하지 못할 수 있어요. 원문을 재수집하면 채워질 수 있어요.',
  },
  noDong: {
    title: '동 정보 없는 결손',
    description: '특정 동 규칙으로는 연결되지 않고 단지 전체 규칙으로만 연결돼요.',
  },
} as const;

export function reasonCountTitle(title: string, count: number): string {
  return `${title} ${formatNumber(count)}건`;
}

/** 원문 미보관 판정 제목. 표본이 전체보다 적으면 표본 기준임을 밝힙니다 */
export function sourceMissingTitle(missing: number, sampled: number, total: number): string {
  const head = `보관된 원문이 없는 결손 ${formatNumber(missing)}건`;
  return total > sampled ? `최근 결손 ${formatNumber(sampled)}건 중 ${head}` : head;
}

export function kaptLoadFailedInline(): string {
  return '이 묶음은 K-apt 수집 실패 단지와 같아요. 새 단지 등록 대신 아파트 동기화 재실행을 요청해 주세요.';
}

export const COMPARE_COPY = {
  title: '원문 ↔ 후보 비교',
  sourceTitle: '원문 요약',
  noCandidates:
    '비교할 후보가 없어요. 아래 "다른 단지 찾기"로 기존 단지를 찾거나, 없으면 새 단지를 등록해 주세요.',
  candidateNote:
    '배경 강조는 서버가 매처 후보에 준 건축연도 경고 행에만 해요. 그 밖의 후보는 값만 나란히 보여 줘요.',
  searchTitle: '다른 단지 찾기',
  otherDistricts: '다른 시군구도 검색',
  registerNew: '새 단지 등록',
  chooseTarget: '이 단지를 대상으로',
  chosenTarget: '연결 대상',
  moreCandidates: '나머지 후보(상세는 링크에서 확인)',
  registeredMissing: (id: number) => `등록한 단지 #${id}를 찾을 수 없어요`,
  candidateGone: (id: number) => `#${id} 없음(병합·이관으로 사라졌을 수 있어요)`,
  warningCheck: '확인 필요',
} as const;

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
  targetRequired: '대상 아파트를 골라 주세요(비교 카드·검색·새 단지 등록)',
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

export const RECOLLECT_COPY = {
  title: '원문 재수집',
  description:
    '공공데이터를 다시 받아 적재 Job을 실행해요(구×월 수만큼 호출). 끝나면 결손 재처리까지 자동으로 해요.',
  districtLabel: '시군구',
  fromLabel: '시작 계약월',
  toLabel: '끝 계약월',
  confirm: '재수집 시작',
  acknowledge: '공공데이터 호출과 적재 Job 실행을 확인했어요',
  districtRequired: '시군구를 골라 주세요',
  ymFormat: 'YYYYMM 형식으로 입력해 주세요',
  ymTooEarly: '200601 이후로 입력해 주세요',
  ymFuture: '이번 달까지만 고를 수 있어요',
  ymOrder: '시작 계약월이 끝 계약월보다 늦어요',
  serverError: '서버 설정 문제로 재수집을 시작하지 못했어요. 적재 담당자에게 알려 주세요.',
} as const;

export function recollectStartedCopy(runKey: string): string {
  return `재수집을 시작했어요(runKey ${runKey}). 끝나면 결손 재처리까지 자동으로 해요. 몇 분 뒤 새로고침해 주세요.`;
}

export function scopeText(aptDong: string): string {
  return scopeLabel(aptDong);
}
