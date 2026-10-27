import { describe, expect, it } from 'vitest';

import type { ExclusionItem } from '@/api/exclusions';
import type { ReprocessSummary } from '@/api/transactionGaps';

import {
  exclusionScopeLabel,
  exclusionTargetCount,
  exclusionsForAptSeq,
  releaseOutcome,
  toExclusionRequest,
} from './exclusionForm';
import { makeGroup } from './testFixtures';

function item(patch: Partial<ExclusionItem>): ExclusionItem {
  return {
    id: 1,
    scope: 'COMPLEX',
    gapKey: null,
    aptSeq: null,
    aptDong: null,
    reason: '사유',
    createdBy: 'ADMIN:9',
    createdAt: '2026-10-27T10:00:00+09:00',
    deletedAt: null,
    deletedBy: null,
    ignoredGaps: 0,
    ...patch,
  };
}

describe('toExclusionRequest', () => {
  it('거래 제외 본문은 scope·gapId·reason 만', () => {
    const result = toExclusionRequest({
      kind: 'TRANSACTION',
      gapId: 5012,
      reason: ' 계약일 오기 신고 ',
    });
    expect(result).toEqual({
      ok: true,
      request: { scope: 'TRANSACTION', gapId: 5012, reason: '계약일 오기 신고' },
    });
    if (result.ok) expect(Object.keys(result.request).sort()).toEqual(['gapId', 'reason', 'scope']);
  });

  it('단지 전체는 aptDong "", 동은 그 값, gapId 키 없음', () => {
    const complex = toExclusionRequest({
      kind: 'COMPLEX',
      aptSeq: '11680-9999',
      scope: { kind: 'COMPLEX' },
      reason: '아파트 아님',
    });
    expect(complex).toEqual({
      ok: true,
      request: { scope: 'COMPLEX', aptSeq: '11680-9999', aptDong: '', reason: '아파트 아님' },
    });
    const dong = toExclusionRequest({
      kind: 'COMPLEX',
      aptSeq: '11680-9999',
      scope: { kind: 'DONG', aptDong: '101' },
      reason: 'x',
    });
    expect(dong.ok && dong.request).toEqual({
      scope: 'COMPLEX',
      aptSeq: '11680-9999',
      aptDong: '101',
      reason: 'x',
    });
  });

  it('범위 미선택·동 비움·사유 공백·500자 초과는 전송하지 않는다', () => {
    expect(toExclusionRequest({ kind: 'COMPLEX', aptSeq: 'a', scope: null, reason: 'x' })).toEqual({
      ok: false,
      field: 'scope',
    });
    expect(
      toExclusionRequest({
        kind: 'COMPLEX',
        aptSeq: 'a',
        scope: { kind: 'DONG', aptDong: ' ' },
        reason: 'x',
      }),
    ).toEqual({ ok: false, field: 'aptDong' });
    expect(toExclusionRequest({ kind: 'TRANSACTION', gapId: 1, reason: '   ' })).toEqual({
      ok: false,
      field: 'reason',
    });
    expect(toExclusionRequest({ kind: 'TRANSACTION', gapId: 1, reason: 'a'.repeat(501) })).toEqual({
      ok: false,
      field: 'reason',
    });
    expect(toExclusionRequest({ kind: 'TRANSACTION', gapId: 1, reason: 'a'.repeat(500) }).ok).toBe(
      true,
    );
  });
});

describe('exclusionsForAptSeq', () => {
  it('단지 범위는 aptSeq 일치, 거래 범위는 "aptSeq|" 접두', () => {
    const items = [
      item({ id: 1, scope: 'COMPLEX', aptSeq: '11680-9999', aptDong: '' }),
      item({ id: 2, scope: 'TRANSACTION', gapKey: '11680-9999|2026-08-15|84.96|1|101' }),
      item({ id: 3, scope: 'TRANSACTION', gapKey: '11680-99990|2026-08-15|84.96|1|101' }),
      item({ id: 4, scope: 'TRANSACTION', gapKey: 'RAW:abc' }),
      item({ id: 5, scope: 'COMPLEX', aptSeq: '11680-99990', aptDong: '' }),
    ];
    expect(exclusionsForAptSeq(items, '11680-9999').map((i) => i.id)).toEqual([1, 2]);
  });
});

describe('표시', () => {
  it('범위 라벨', () => {
    expect(exclusionScopeLabel(item({ scope: 'COMPLEX', aptSeq: '11680-9999', aptDong: '' }))).toBe(
      '11680-9999 · 단지 전체',
    );
    expect(
      exclusionScopeLabel(item({ scope: 'COMPLEX', aptSeq: '11680-9999', aptDong: '101' })),
    ).toBe('11680-9999 · 101동');
    expect(exclusionScopeLabel(item({ scope: 'TRANSACTION', gapKey: 'k|1' }))).toBe(
      '거래 1건 · k|1',
    );
  });

  it('확인창 건수: 단지 전체 = 묶음 건수, 동 = 그 동 건수', () => {
    const group = makeGroup();
    expect(exclusionTargetCount(group, { kind: 'COMPLEX' })).toBe(12);
    expect(exclusionTargetCount(group, { kind: 'DONG', aptDong: '101' })).toBe(7);
    expect(exclusionTargetCount(group, { kind: 'DONG', aptDong: '999' })).toBe(0);
    expect(exclusionTargetCount(group, null)).toBeNull();
  });
});

describe('제외 해제 결과(m1)', () => {
  const reprocess = (patch: Partial<ReprocessSummary> = {}): ReprocessSummary => ({
    status: 'COMPLETED',
    targeted: 15,
    resolved: 15,
    stillFailed: 0,
    skipped: 0,
    failedWithError: 0,
    excluded: 0,
    ...patch,
  });

  it('재처리 끝남·여전히 실패 0·오류 0 이면 성공', () => {
    expect(releaseOutcome({ status: 'DELETED', reprocess: reprocess() })).toBe('success');
  });

  it('재처리 중단(FAILED)·여전히 실패·오류가 있으면 경고(성공 표시 안 함)', () => {
    expect(releaseOutcome({ status: 'DELETED', reprocess: reprocess({ status: 'FAILED' }) })).toBe(
      'warning',
    );
    expect(
      releaseOutcome({ status: 'DELETED', reprocess: reprocess({ resolved: 13, stillFailed: 2 }) }),
    ).toBe('warning');
    expect(
      releaseOutcome({ status: 'DELETED', reprocess: reprocess({ failedWithError: 1 }) }),
    ).toBe('warning');
  });

  it('이미 해제된 규칙', () => {
    expect(
      releaseOutcome({ status: 'ALREADY_DELETED', reprocess: reprocess({ status: 'NOT_RUN' }) }),
    ).toBe('already');
  });
});
