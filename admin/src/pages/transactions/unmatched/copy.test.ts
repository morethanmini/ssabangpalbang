import { describe, expect, it } from 'vitest';

import * as copy from './copy';
import { groupStateTags } from './groupSummary';
import * as labels from './labels';
import {
  evidenceTags,
  recommendationNotes,
  recommendationNotice,
  representativeText,
  type RecommendationState,
} from './recommendation';
import { makeGeoCandidate, makeGroup, makeRecommendation } from './testFixtures';

function collectStrings(value: unknown, out: string[] = []): string[] {
  if (typeof value === 'string') out.push(value);
  else if (Array.isArray(value)) value.forEach((item) => collectStrings(item, out));
  else if (value && typeof value === 'object' && !(value instanceof RegExp))
    Object.values(value).forEach((item) => collectStrings(item, out));
  return out;
}

const baseState: RecommendationState = {
  data: null,
  loading: false,
  geocoding: false,
  unsupported: false,
  loadError: null,
  geocodeError: null,
};

/** 거리 추천 상태별 안내·근거 태그·대표 주소 줄(모든 분기) */
function recommendationStrings(): string[] {
  const data = makeRecommendation();
  const states: RecommendationState[] = [
    { ...baseState, loading: true },
    { ...baseState, geocoding: true },
    { ...baseState, unsupported: true },
    { ...baseState, data: { ...data, status: 'NOT_GEOCODED', candidates: [] } },
    { ...baseState, data: { ...data, status: 'NOT_FOUND', candidates: [] } },
    { ...baseState, data: { ...data, status: 'NO_ADDRESS', candidates: [] } },
    { ...baseState, data: { ...data, status: 'SKIPPED_NO_APARTMENT', candidates: [] } },
    {
      ...baseState,
      data: {
        ...data,
        status: 'FAILED',
        candidates: [],
        failure: { errorCode: 'KAKAO_HTTP_503', attemptCount: 2, attemptedAt: '' },
      },
    },
    {
      ...baseState,
      data: {
        ...data,
        candidates: [],
        emptyReason: 'NONE_WITHIN_RADIUS',
        nearestDistanceMeters: 1420,
      },
    },
    {
      ...baseState,
      data: { ...data, candidates: [], emptyReason: 'NO_APARTMENT_IN_LEGAL_DONG' },
    },
    { ...baseState, data: { ...data, status: 'SOMETHING_NEW', candidates: [] } },
    { ...baseState, data: { ...data, stale: true, hiddenTiedCount: 1 } },
  ];
  const out: string[] = [];
  for (const state of states) {
    const notice = recommendationNotice(state);
    if (notice) out.push(notice.message);
    out.push(...recommendationNotes(state));
  }
  const tagged = makeGeoCandidate({
    linkedTransactionCount: 160,
    removedRule: true,
    buildYearDiff: 4,
  });
  out.push(...evidenceTags(tagged, data.representative).map((tag) => tag.label));
  out.push(representativeText(data.representative) ?? '');
  out.push(
    representativeText({ ...data.representative!, addressKind: 'ROAD' }) ?? '',
    copy.kakaoBuildingNameCopy('중계그린아파트 A,B 상가'),
    copy.geocodeFailedCopy(null, null),
    copy.unknownRecommendationCopy('X'),
  );
  return out;
}

describe('미매칭 화면 문구', () => {
  const { FORBIDDEN_PATTERNS, ...rest } = copy;
  const group = makeGroup({
    countsByReason: { REVIEW_REQUIRED: 3, AMBIGUOUS_MATCH: 1, INVALID_FIELD: 2 },
    countsByDong: { '': 4, '101': 7 },
    activeRules: [{ ruleId: 17, aptDong: '103', apartmentId: 3382, apartmentName: null }],
    storedTransactionCount: 2,
  });
  const generated = [
    copy.nameWithMore(['역삼미등록빌', '역삼 미등록빌']),
    copy.kaptLoadFailedInline(),
    copy.COMPARE_COPY.registeredMissing(4001),
    copy.COMPARE_COPY.candidateGone(3383),
    copy.previewCountsText(7, 5, 0),
    copy.existingAffectedCopy(5),
    copy.otherRuleCopy(17, 3382),
    copy.sameRuleCopy(17),
    copy.untouchedNotice(3),
    copy.untouchedNotice(null),
    copy.partialTitle(5, 0),
    copy.untouchedLinkCopy(2107, 3),
    copy.targetGoneCopy(3382),
    copy.successTitle(17, true, 7, 0),
    copy.successTitle(17, false, 5, 2),
    copy.partialTitle(5, 2),
    copy.failedTitle(17, 3),
    copy.skippedTitle(17, true),
    copy.skippedTitle(17, false),
    copy.skippedSourceCopy(2),
    copy.errorCountCopy(1),
    copy.deleteConfirmCopy(3382),
    copy.attachedCopy(12),
    copy.complexExclusionConfirm('단지 전체', 12),
    copy.exclusionCreatedCopy(3, 1),
    copy.exclusionExistsCopy(3, true),
    copy.complexExistingCopy(2),
    copy.complexExistingCopy(null),
    copy.releaseConfirmCopy(12),
    copy.releaseResultCopy({
      reopenedGaps: 12,
      recreatedFromSource: 3,
      targeted: 15,
      resolved: 0,
      stillFailed: 15,
    }),
    copy.SOURCE_COPY.stored(901, 2107),
    copy.SOURCE_COPY.kept(2),
    copy.filterUnsupportedDetail('11500-2222', '11680-9999'),
    copy.detachedAfterDeleteCopy(17, 3),
    copy.releaseTitle(3, { status: 'COMPLETED', stillFailed: 0, failedWithError: 0 }),
    copy.releaseTitle(3, { status: 'COMPLETED', stillFailed: 2, failedWithError: 1 }),
    copy.releaseTitle(3, { status: 'COMPLETED', stillFailed: 0, failedWithError: 1 }),
    copy.releaseTitle(3, { status: 'FAILED', stillFailed: 0, failedWithError: 4 }),
    copy.scopeText(''),
    copy.scopeText('101'),
    ...collectStrings(groupStateTags(group)),
    ...recommendationStrings(),
  ];
  const all = [...collectStrings(rest), ...collectStrings(labels), ...generated];

  it('문구가 비어 있지 않다', () => {
    expect(all.length).toBeGreaterThan(120);
    for (const text of all) expect(text.trim()).not.toBe('');
  });

  it.each(FORBIDDEN_PATTERNS.map((pattern) => [String(pattern), pattern] as const))(
    '어떤 문구·라벨에도 %s 가 없다',
    (_, pattern) => {
      for (const text of all) expect(text).not.toMatch(pattern);
    },
  );

  it('금지어 목록은 스펙의 8개 패턴이다(거리 추천에서 확률 표기 2개 추가)', () => {
    expect(FORBIDDEN_PATTERNS.map(String)).toEqual([
      '/미등재(?! 의심)/',
      '/K-apt에 없/',
      '/등재되지 않/',
      '/오매칭/',
      '/전수/',
      '/잘못 (연결|붙)/',
      '/확률/',
      String(/%\s*(일치|가능)/),
    ]);
  });

  it('"미등재 의심"이 들어간 문구에는 항상 "확정할 수 없"이 함께 있다', () => {
    // 판정 카드를 지워 지금은 이 문구가 없지만, 다시 쓰면 같은 규칙을 지킵니다
    const suspect = all.filter((text) => text.includes('미등재 의심'));
    for (const text of suspect) expect(text).toContain('확정할 수 없');
  });

  it('금지 패턴은 확정 표현을 실제로 잡는다', () => {
    const samples = [
      'K-apt 미등재 단지',
      'K-apt에 없는 단지',
      '등재되지 않은',
      '오매칭',
      '전수 결과',
      '잘못 연결됨',
      '일치 확률 90',
      '95% 일치',
    ];
    samples.forEach((sample, index) => expect(sample).toMatch(FORBIDDEN_PATTERNS[index]));
    expect('미등재 의심').not.toMatch(FORBIDDEN_PATTERNS[0]);
    expect('70 % 가능').toMatch(FORBIDDEN_PATTERNS[7]);
  });

  it('거리 추천 문구에 % 기호 자체가 없다', () => {
    for (const text of recommendationStrings()) expect(text).not.toContain('%');
  });
});
