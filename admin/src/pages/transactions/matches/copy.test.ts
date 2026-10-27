import { describe, expect, it } from 'vitest';

import * as copy from './copy';
import * as labels from './labels';

function collectStrings(value: unknown, out: string[] = []): string[] {
  if (typeof value === 'string') out.push(value);
  else if (Array.isArray(value)) value.forEach((item) => collectStrings(item, out));
  else if (value && typeof value === 'object' && !(value instanceof RegExp))
    Object.values(value).forEach((item) => collectStrings(item, out));
  return out;
}

describe('검수·재연결 화면 문구', () => {
  const { FORBIDDEN_PATTERNS, ...rest } = copy;
  const generated = [
    copy.sourceMissingTag(20),
    copy.candidateGoneLabel(2202),
    copy.resultSuccessTitle(12),
    copy.skippedNoSourceCopy(3),
    copy.releaseRemainingCopy(8),
    copy.ruleConflictCopy(17, 3383),
    copy.ruleConflictCopy(null, null),
    copy.dongRulePrecedenceCopy('101', 18, 3382),
    copy.previewTitle('11680-9001', ''),
    copy.previewTitle('11680-9999', '101'),
    copy.releasePreviewCopy({
      ruleId: 17,
      ruleDetachCount: 12,
      changes: [{ fromApartmentId: 501, toApartmentId: 2201, count: 4 }],
      detachCount: 8,
    }),
    copy.releasePreviewCopy({ ruleId: 17, ruleDetachCount: 3, changes: [], detachCount: 3 }),
    copy.RELINK_COPY.ruleIdReplaced(17, 18),
    labels.scopeLabel(''),
    labels.scopeLabel('101'),
    copy.releasePendingCopy(12),
  ];
  const all = [...collectStrings(rest), ...collectStrings(labels), ...generated];

  it('문구가 비어 있지 않다', () => {
    expect(all.length).toBeGreaterThan(80);
  });

  it.each(FORBIDDEN_PATTERNS.map((pattern) => [String(pattern), pattern] as const))(
    '어떤 문구·라벨에도 %s 가 없다',
    (_, pattern) => {
      for (const text of all) expect(text).not.toMatch(pattern);
    },
  );

  it('금지어 목록은 스펙의 6개 패턴이다', () => {
    expect(FORBIDDEN_PATTERNS.map(String)).toEqual([
      '/오매칭/',
      '/미등재/',
      '/등재되지 않/',
      '/K-apt에 없/',
      '/전수/',
      '/잘못 (연결|붙)/',
    ]);
  });

  it('경고 라벨은 "확인 필요"로 끝나고 합계 표현이 없다', () => {
    expect(labels.WARNING_LABELS.ADDRESS_MISMATCH).toBe('주소 차이 확인 필요');
    expect(labels.WARNING_LABELS.BUILD_YEAR_GAP).toBe('건축연도 차이 확인 필요');
    for (const label of Object.values(labels.WARNING_LABELS)) expect(label).toMatch(/확인 필요$/);
    for (const text of all) expect(text).not.toMatch(/경고 \d+건/);
  });

  it('원문 없음·읽지 못함·후보 없음·빈 목록 문구', () => {
    expect(copy.sourceMissingTag(20)).toBe('원문 없는 거래 20건');
    expect(copy.SOURCE_COPY.missingNoWarnings).toContain(
      '원문 표본이 없어 차이 경고를 계산하지 않았어요',
    );
    expect(copy.SOURCE_COPY.unreadable).toContain('원문 표본을 읽지 못했어요');
    expect(copy.DETAIL_COPY.noCandidates).toBe(
      '자동으로 찾은 다른 후보가 없어요. 표기 차이로 못 찾았을 수 있어요.',
    );
    expect(copy.LIST_COPY.emptyFiltered).toBe('조건에 맞는 연결이 없어요');
    expect(copy.LIST_COPY.emptyAll).toBe(
      '검수할 저장 거래 연결이 없어요(aptSeq가 없는 옛 저장분은 나오지 않아요)',
    );
    expect(copy.LIST_COPY.suspectEmpty).toBe('의심 연결 없음');
  });

  it('해제 미리보기·결과 요약', () => {
    expect(generated[10]).toBe(
      '규칙 #17로 붙은 12건을 떼어내요. 4건은 다른 후보(#2201)로 다시 붙고, 8건은 후보가 없어 미매칭(결손)으로 남아 단지 상세·지도·최근 거래 등 일반 조회에서 빠져요.',
    );
    expect(copy.releaseRemainingCopy(8)).toBe(
      '8건은 다른 후보가 없어 미매칭(결손)으로 남아 일반 조회에서 빠졌어요.',
    );
    // 복구 단계 전: 남을 결손을 단정하지 않음(미매칭으로 남았다고 말하지 않음)
    const pending = copy.releasePendingCopy(12);
    expect(pending).toContain('12건');
    expect(pending).toContain('아직 정해지지 않았어요');
    expect(pending).not.toContain('남아 일반 조회에서 빠졌어요');
    expect(copy.ruleConflictCopy(17, 3383)).toBe(
      '같은 범위에 #3383으로 가는 규칙 #17이 있어요. 규칙 변경으로 바꿀 수 있어요.',
    );
    expect(copy.dongRulePrecedenceCopy('101', 18, 3382)).toBe(
      '101동은 동 규칙 #18 → #3382가 먼저 적용돼요',
    );
  });

  it('범위 라벨: 빈 동은 단지 전체, "동"이 붙은 값은 그대로', () => {
    expect(labels.scopeLabel('')).toBe('단지 전체');
    expect(labels.scopeLabel('  ')).toBe('단지 전체');
    expect(labels.scopeLabel('101')).toBe('101동');
    expect(labels.scopeLabel('101동')).toBe('101동');
  });

  it('라벨: 모르는 코드는 원래 값, 전환 이력은 운영 표시', () => {
    expect(labels.labelOf(labels.MATCH_METHOD_LABELS, 'NAME_PARTIAL')).toBe('부분일치(v1)');
    expect(labels.labelOf(labels.MATCH_METHOD_LABELS, 'FUTURE_METHOD')).toBe('FUTURE_METHOD');
    expect(labels.labelOf(labels.MATCH_METHOD_LABELS, null)).toBe('—');
    expect(labels.RELINK_OPERATION_LABELS.NAME_PARTIAL_CONVERSION).toBe('부분일치 전환(운영)');
    expect(labels.REVIEW_STATUS_LABELS.STALE).toBe('재검토 필요');
  });
});
