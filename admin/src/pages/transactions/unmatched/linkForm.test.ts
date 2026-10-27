import { describe, expect, it } from 'vitest';

import type { MatchRuleItem, MatchRulePreview, MatchRuleRequest } from '@/api/matchRules';
import type { ReprocessSummary } from '@/api/transactionGaps';
import { buildRelinkUrl } from '@/pages/transactions/matches/relinkLink';

import {
  applyBlock,
  applyGate,
  canApply,
  deleteDetachedNotice,
  findScopeRule,
  hasSameRule,
  isZeroComplexPreview,
  linkedSnapshot,
  matchRulePreviewKey,
  reprocessOutcome,
  ruleRelinkPrefill,
  toMatchRuleRequest,
  untouchedStoredLinks,
} from './linkForm';

const APT_SEQ = '11680-9999';

function preview(patch: Partial<MatchRulePreview> = {}): MatchRulePreview {
  return {
    pendingGapsCovered: 7,
    pendingGapsNotCovered: 5,
    existingTransactionsAffected: 0,
    representable: true,
    blockReason: null,
    splitComplexWarning: false,
    candidateApartmentIds: [3382, 3383],
    activeRule: null,
    ingestRunning: false,
    ...patch,
  };
}

function summary(patch: Partial<ReprocessSummary> = {}): ReprocessSummary {
  return {
    status: 'COMPLETED',
    targeted: 0,
    resolved: 0,
    stillFailed: 0,
    skipped: 0,
    failedWithError: 0,
    excluded: 0,
    ...patch,
  };
}

const complex: MatchRuleRequest = { aptSeq: APT_SEQ, aptDong: '', apartmentId: 3382 };
const returnTo = `/transactions/unmatched?aptSeq=${APT_SEQ}`;

describe('toMatchRuleRequest', () => {
  it('범위를 고르지 않으면 scope 오류', () => {
    expect(toMatchRuleRequest(APT_SEQ, null, 3382)).toEqual({ ok: false, field: 'scope' });
  });

  it('특정 동 + 빈 동은 aptDong 오류(단지 전체로 바꾸지 않음)', () => {
    expect(toMatchRuleRequest(APT_SEQ, { kind: 'DONG', aptDong: '  ' }, 3382)).toEqual({
      ok: false,
      field: 'aptDong',
    });
    expect(toMatchRuleRequest(APT_SEQ, { kind: 'DONG', aptDong: '1'.repeat(31) }, 3382)).toEqual({
      ok: false,
      field: 'aptDong',
    });
  });

  it('대상이 없으면 apartmentId 오류', () => {
    expect(toMatchRuleRequest(APT_SEQ, { kind: 'COMPLEX' }, null)).toEqual({
      ok: false,
      field: 'apartmentId',
    });
  });

  it('단지 전체는 aptDong "", 101동은 "101"', () => {
    expect(toMatchRuleRequest(APT_SEQ, { kind: 'COMPLEX' }, 3382)).toEqual({
      ok: true,
      request: { aptSeq: APT_SEQ, aptDong: '', apartmentId: 3382 },
    });
    expect(toMatchRuleRequest(APT_SEQ, { kind: 'DONG', aptDong: ' 101 ' }, 3382)).toEqual({
      ok: true,
      request: { aptSeq: APT_SEQ, aptDong: '101', apartmentId: 3382 },
    });
  });
});

describe('적용 가능 판정', () => {
  const key = matchRulePreviewKey(complex);

  it('미리보기·같은 입력·확인 체크가 있으면 적용 가능', () => {
    expect(
      canApply({
        preview: preview(),
        request: complex,
        previewKey: key,
        currentKey: key,
        acknowledged: true,
      }),
    ).toBe(true);
    expect(
      applyGate({
        preview: preview(),
        request: complex,
        previewKey: key,
        currentKey: key,
        acknowledged: false,
      }),
    ).toBe('NEEDS_ACK');
  });

  it('미리보기 뒤 범위·대상이 바뀌면 STALE', () => {
    const other = matchRulePreviewKey({ ...complex, apartmentId: 3383 });
    expect(
      applyGate({
        preview: preview(),
        request: complex,
        previewKey: key,
        currentKey: other,
        acknowledged: true,
      }),
    ).toBe('STALE');
    expect(
      applyGate({
        preview: preview(),
        request: complex,
        previewKey: key,
        currentKey: matchRulePreviewKey({ ...complex, aptDong: '101' }),
        acknowledged: true,
      }),
    ).toBe('STALE');
    expect(
      applyGate({
        preview: null,
        request: null,
        previewKey: null,
        currentKey: key,
        acknowledged: true,
      }),
    ).toBe('NO_PREVIEW');
  });

  it('차단이 있으면 BLOCKED', () => {
    expect(
      applyGate({
        preview: preview({ ingestRunning: true }),
        request: complex,
        previewKey: key,
        currentKey: key,
        acknowledged: true,
      }),
    ).toBe('BLOCKED');
  });
});

describe('applyBlock', () => {
  it('저장 거래 영향 → RULE_APPLY 재연결 URL', () => {
    const block = applyBlock(
      preview({ blockReason: 'EXISTING_TRANSACTIONS_AFFECTED', existingTransactionsAffected: 5 }),
      complex,
    );
    expect(block?.kind).toBe('RELINK');
    if (block?.kind !== 'RELINK') throw new Error('RELINK 아님');
    const url = buildRelinkUrl(block.prefill, { from: 'unmatched', returnTo });
    expect(url).toBe(
      `/transactions/matches/relink?aptSeq=${APT_SEQ}&scope=COMPLEX&type=RULE_APPLY&apartmentId=3382&from=unmatched&returnTo=${encodeURIComponent(returnTo)}`,
    );
  });

  it('다른 아파트 규칙 → RULE_UPDATE(ruleId, 요청 대상)', () => {
    const block = applyBlock(preview({ activeRule: { ruleId: 17, apartmentId: 3382 } }), {
      aptSeq: APT_SEQ,
      aptDong: '101',
      apartmentId: 3383,
    });
    if (block?.kind !== 'RELINK') throw new Error('RELINK 아님');
    expect(block.reason).toBe('OTHER_RULE');
    expect(buildRelinkUrl(block.prefill, { from: 'unmatched' })).toBe(
      `/transactions/matches/relink?aptSeq=${APT_SEQ}&scope=DONG&aptDong=101&type=RULE_UPDATE&ruleId=17&apartmentId=3383&from=unmatched`,
    );
  });

  it('실행 중·덮을 결손 없음', () => {
    expect(applyBlock(preview({ ingestRunning: true }), complex)).toEqual({
      kind: 'INGEST_RUNNING',
    });
    expect(applyBlock(preview({ blockReason: 'NOTHING_TO_COVER' }), complex)).toEqual({
      kind: 'NOTHING_TO_COVER',
    });
    expect(applyBlock(preview(), complex)).toBeNull();
  });

  it('같은 범위·같은 대상 규칙이면(다시 처리) 저장 거래·덮을 결손 차단을 보지 않는다', () => {
    const same = { activeRule: { ruleId: 17, apartmentId: 3382 } };
    expect(
      applyBlock(preview({ ...same, blockReason: 'EXISTING_TRANSACTIONS_AFFECTED' }), complex),
    ).toBeNull();
    expect(applyBlock(preview({ ...same, blockReason: 'NOTHING_TO_COVER' }), complex)).toBeNull();
    expect(applyBlock(preview({ ...same, ingestRunning: true }), complex)).toEqual({
      kind: 'INGEST_RUNNING',
    });
  });

  it('단지 전체 0건 미리보기', () => {
    expect(isZeroComplexPreview(preview({ pendingGapsCovered: 0 }), complex)).toBe(true);
    expect(
      isZeroComplexPreview(preview({ pendingGapsCovered: 0 }), { ...complex, aptDong: '101' }),
    ).toBe(false);
  });
});

describe('reprocessOutcome', () => {
  it('성공·일부·실패·건너뜀', () => {
    expect(
      reprocessOutcome({ created: true, reprocess: summary({ targeted: 7, resolved: 7 }) }),
    ).toBe('success');
    expect(
      reprocessOutcome({
        created: true,
        reprocess: summary({ targeted: 7, resolved: 5, stillFailed: 2 }),
      }),
    ).toBe('partial');
    expect(
      reprocessOutcome({
        created: true,
        reprocess: summary({ status: 'FAILED', failedWithError: 3 }),
      }),
    ).toBe('failed');
    expect(reprocessOutcome({ created: false, reprocess: summary() })).toBe('skipped');
  });

  it('건너뜀·오류가 있으면 성공이 아니다', () => {
    expect(
      reprocessOutcome({
        created: true,
        reprocess: summary({ targeted: 3, resolved: 2, skipped: 1 }),
      }),
    ).toBe('partial');
    expect(
      reprocessOutcome({
        created: true,
        reprocess: summary({ targeted: 3, resolved: 2, failedWithError: 1 }),
      }),
    ).toBe('partial');
  });
});

describe('규칙·저장 거래', () => {
  const rule = (patch: Partial<MatchRuleItem>): MatchRuleItem => ({
    id: 17,
    aptSeq: APT_SEQ,
    aptDong: '103',
    apartmentId: 3382,
    apartmentName: null,
    createdBy: 9,
    createdAt: '2026-10-27T10:00:00+09:00',
    updatedAt: '2026-10-27T10:00:00+09:00',
    deletedAt: null,
    ...patch,
  });

  it('findScopeRule 은 227 과 같은 trim 비교·살아 있는 규칙만', () => {
    const rules = [rule({ id: 1, deletedAt: '2026-10-01T00:00:00+09:00' }), rule({ id: 17 })];
    expect(findScopeRule(rules, ` ${APT_SEQ}`, '103 ')?.id).toBe(17);
    expect(findScopeRule(rules, APT_SEQ, '')).toBeNull();
  });

  it('규칙 삭제 → RULE_RELEASE 재연결 URL', () => {
    expect(buildRelinkUrl(ruleRelinkPrefill(rule({}), 'RULE_RELEASE'), { from: 'unmatched' })).toBe(
      `/transactions/matches/relink?aptSeq=${APT_SEQ}&scope=DONG&aptDong=103&type=RULE_RELEASE&ruleId=17&from=unmatched`,
    );
  });

  it('결과 불명 뒤 같은 규칙 확인', () => {
    expect(hasSameRule([rule({ aptDong: '' })], complex)).toBe(true);
    expect(hasSameRule([rule({ aptDong: '', apartmentId: 1 })], complex)).toBe(false);
    expect(hasSameRule(undefined, complex)).toBe(false);
  });

  it('대상이 아닌 아파트의 저장 거래', () => {
    expect(
      untouchedStoredLinks(
        [
          { apartmentId: 2107, name: 'a', transactionCount: 3 },
          { apartmentId: 3382, name: 'b', transactionCount: 2 },
        ],
        3382,
      ),
    ).toEqual([{ apartmentId: 2107, name: 'a', transactionCount: 3 }]);
  });
});

describe('적용 직전 저장 거래 스냅샷(m3)', () => {
  const before = [
    { apartmentId: 2107, name: 'a', transactionCount: 3 },
    { apartmentId: 3382, name: 'b', transactionCount: 0 },
  ];

  it('지금 묶음이 있으면 그 값', () => {
    expect(linkedSnapshot(before, null)).toBe(before);
    expect(linkedSnapshot([], { linkedApartments: before })).toEqual([]);
  });

  it('전부 해결돼 묶음이 사라진 뒤 다시 처리하면 이전 결과에 보관한 값을 유지', () => {
    const snapshot = linkedSnapshot(null, { linkedApartments: before });
    expect(snapshot).toBe(before);
    expect(untouchedStoredLinks(snapshot, 3382)).toEqual([before[0]]);
  });

  it('묶음도 이전 결과도 없으면 빈 목록', () => {
    expect(linkedSnapshot(null, null)).toEqual([]);
  });
});

describe('규칙 삭제 응답(m2)', () => {
  it('미리보기가 0건이었어도 응답 detachedTransactions >0 이면 경고', () => {
    expect(deleteDetachedNotice({ status: 'DELETED', detachedTransactions: 3 })).toEqual({
      detached: 3,
    });
  });

  it('0건이면 삭제 완료, 이미 지운 규칙이면 already', () => {
    expect(deleteDetachedNotice({ status: 'DELETED', detachedTransactions: 0 })).toBe('deleted');
    expect(deleteDetachedNotice({ status: 'ALREADY_DELETED', detachedTransactions: 0 })).toBe(
      'already',
    );
  });
});
