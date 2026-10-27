import { describe, expect, it } from 'vitest';

import * as copy from './copy';
import { groupFindings, groupStateTags } from './groupSummary';
import * as labels from './labels';
import { makeGroup } from './testFixtures';

function collectStrings(value: unknown, out: string[] = []): string[] {
  if (typeof value === 'string') out.push(value);
  else if (Array.isArray(value)) value.forEach((item) => collectStrings(item, out));
  else if (value && typeof value === 'object' && !(value instanceof RegExp))
    Object.values(value).forEach((item) => collectStrings(item, out));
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
  const notFound = makeGroup({
    candidateApartmentIds: [],
    candidateWarnings: [],
    countsByReason: { APARTMENT_NOT_FOUND: 12 },
  });
  const generated = [
    copy.summarySourceText(12),
    copy.nameWithMore(['역삼미등록빌', '역삼 미등록빌']),
    copy.sourceMissingTitle(5, 100, 340),
    copy.sourceMissingTitle(5, 12, 12),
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
    copy.recollectStartedCopy('20261023_004'),
    copy.filterUnsupportedDetail('11500-2222', '11680-9999'),
    copy.detachedAfterDeleteCopy(17, 3),
    copy.releaseTitle(3, { status: 'COMPLETED', stillFailed: 0, failedWithError: 0 }),
    copy.releaseTitle(3, { status: 'COMPLETED', stillFailed: 2, failedWithError: 1 }),
    copy.releaseTitle(3, { status: 'COMPLETED', stillFailed: 0, failedWithError: 1 }),
    copy.releaseTitle(3, { status: 'FAILED', stillFailed: 0, failedWithError: 4 }),
    copy.scopeText(''),
    copy.scopeText('101'),
    ...collectStrings(groupStateTags(group)),
    ...collectStrings(
      groupFindings(group, { sourceMissing: { missing: 5, sampled: 100, total: 340 } }),
    ),
    ...collectStrings(
      groupFindings(notFound, {
        duplicate: { verdict: 'NO_CANDIDATE', candidates: [], kaptLoadFailures: [] },
      }),
    ),
    ...collectStrings(
      groupFindings(notFound, {
        duplicate: { verdict: 'KAPT_LOAD_FAILED', candidates: [], kaptLoadFailures: [] },
      }),
    ),
    ...collectStrings(groupFindings(notFound, { duplicate: 'UNCHECKABLE' })),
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

  it('금지어 목록은 스펙의 6개 패턴이다', () => {
    expect(FORBIDDEN_PATTERNS.map(String)).toEqual([
      '/미등재(?! 의심)/',
      '/K-apt에 없/',
      '/등재되지 않/',
      '/오매칭/',
      '/전수/',
      '/잘못 (연결|붙)/',
    ]);
  });

  it('"미등재 의심"이 들어간 문구에는 항상 "확정할 수 없"이 함께 있다', () => {
    const suspect = all.filter((text) => text.includes('미등재 의심'));
    expect(suspect.length).toBeGreaterThan(0);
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
    ];
    samples.forEach((sample, index) => expect(sample).toMatch(FORBIDDEN_PATTERNS[index]));
    expect('미등재 의심').not.toMatch(FORBIDDEN_PATTERNS[0]);
  });
});
