import { describe, expect, it } from 'vitest';

import type { MatchRuleItem } from '@/api/matchRules';
import type { RelinkPreview, RelinkTargetType } from '@/api/relinks';

import {
  EMPTY_RELINK_FORM,
  applyConflictSuggestion,
  availableTargetTypes,
  canExecute,
  dongRulesOf,
  executeBlock,
  fetchedTableState,
  findScopeRule,
  isNoopPreview,
  isPrefilledScope,
  isSameScope,
  relinkFormBlock,
  relinkPreviewKey,
  showTypeMismatch,
  summarizeRelease,
  toRelinkRequest,
  validateYearMonthRange,
  type RelinkFormState,
} from './relinkForm';
import type { RelinkScopeChoice } from './relinkLink';

function rule(overrides: Partial<MatchRuleItem> = {}): MatchRuleItem {
  return {
    id: 17,
    aptSeq: '11680-9999',
    aptDong: '101',
    apartmentId: 3382,
    apartmentName: '역삼테스트',
    createdBy: 9,
    createdAt: '2026-10-20T10:00:00+09:00',
    updatedAt: '2026-10-20T10:00:00+09:00',
    deletedAt: null,
    ...overrides,
  };
}

const RULES = [
  rule(),
  rule({ id: 18, aptDong: '102', apartmentId: 3383 }),
  rule({ id: 19, aptDong: '', deletedAt: '2026-10-21T10:00:00+09:00' }),
  rule({ id: 20, aptSeq: '11680-9001', aptDong: ' ' }),
];

function form(overrides: Partial<RelinkFormState> = {}): RelinkFormState {
  return {
    ...EMPTY_RELINK_FORM,
    aptSeq: '11680-9001',
    scope: { kind: 'COMPLEX' },
    type: 'REMATCH',
    reason: '원문 대조 결과 다른 단지',
    ...overrides,
  };
}

const READY = { scopeRule: null, rulesReady: true };

describe('범위 규칙·목표 종류', () => {
  it('범위 키의 살아 있는 규칙(trim 비교, 지운 규칙 제외)', () => {
    expect(findScopeRule(RULES, '11680-9999', '101')?.id).toBe(17);
    expect(findScopeRule(RULES, '11680-9999', '')).toBeNull();
    expect(findScopeRule(RULES, '11680-9001', '')?.id).toBe(20);
  });

  it('규칙 없음 → 적용·재판정, 규칙 있음 → 변경·해제·재판정', () => {
    expect(availableTargetTypes(findScopeRule([], '11680-9001', ''))).toEqual([
      'RULE_APPLY',
      'REMATCH',
    ]);
    expect(availableTargetTypes(findScopeRule(RULES, '11680-9999', '101'))).toEqual([
      'RULE_UPDATE',
      'RULE_RELEASE',
      'REMATCH',
    ]);
  });

  it('단지 전체 범위에서 먼저 적용되는 동 규칙', () => {
    expect(dongRulesOf(RULES, '11680-9999').map((item) => item.id)).toEqual([17, 18]);
  });
});

describe('toRelinkRequest(D2)', () => {
  it('범위를 고르지 않으면 요청 없음', () => {
    expect(toRelinkRequest(form({ scope: null }), READY)).toBeNull();
    expect(relinkFormBlock(form({ scope: null }), READY)?.message).toBe('범위를 먼저 골라 주세요.');
  });

  it('규칙 적용: 기간 키 없음, 단지 전체는 aptDong ""', () => {
    const request = toRelinkRequest(
      form({ type: 'RULE_APPLY', apartmentId: 501, fromYm: '202401', toYm: '202412' }),
      READY,
    );
    expect(request).toEqual({
      aptSeq: '11680-9001',
      aptDong: '',
      target: { type: 'RULE_APPLY', apartmentId: 501 },
      reason: '원문 대조 결과 다른 단지',
    });
    expect(request && 'fromYm' in request).toBe(false);
    expect(request && 'toYm' in request).toBe(false);
  });

  it('규칙 변경: ruleId 는 범위 규칙으로 고정, 기간 키 없음, trim', () => {
    const scopeRule = findScopeRule(RULES, '11680-9999', '101');
    const request = toRelinkRequest(
      form({
        aptSeq: ' 11680-9999 ',
        scope: { kind: 'DONG', aptDong: ' 101 ' },
        type: 'RULE_UPDATE',
        ruleId: 99,
        apartmentId: 4001,
        fromYm: '202401',
        reason: '  사유  ',
      }),
      { scopeRule, rulesReady: true },
    );
    expect(request).toEqual({
      aptSeq: '11680-9999',
      aptDong: '101',
      target: { type: 'RULE_UPDATE', ruleId: 17, apartmentId: 4001 },
      reason: '사유',
    });
  });

  it('규칙 해제: 아파트·기간 키 없음', () => {
    const scopeRule = findScopeRule(RULES, '11680-9999', '101');
    const request = toRelinkRequest(
      form({
        aptSeq: '11680-9999',
        scope: { kind: 'DONG', aptDong: '101' },
        type: 'RULE_RELEASE',
        apartmentId: 3382,
        toYm: '202412',
      }),
      { scopeRule, rulesReady: true },
    );
    expect(request?.target).toEqual({ type: 'RULE_RELEASE', ruleId: 17 });
    expect(request && 'fromYm' in request).toBe(false);
    expect(request && 'toYm' in request).toBe(false);
  });

  it('재판정: 기간 비우면 키 없음, 202401~202412 면 그대로', () => {
    const all = toRelinkRequest(form(), READY);
    expect(all && 'fromYm' in all).toBe(false);
    expect(all && 'toYm' in all).toBe(false);
    expect(toRelinkRequest(form({ fromYm: '202401', toYm: '202412' }), READY)).toMatchObject({
      fromYm: '202401',
      toYm: '202412',
      target: { type: 'REMATCH' },
    });
    expect(toRelinkRequest(form({ fromYm: '202401' }), READY)).toMatchObject({ fromYm: '202401' });
  });

  it('기간 형식·순서 오류는 입력 단계에서 막는다', () => {
    expect(validateYearMonthRange('202413', '')).toMatchObject({ fromYm: expect.any(String) });
    expect(validateYearMonthRange('202412', '202401').toYm).not.toBeNull();
    expect(validateYearMonthRange('', '')).toEqual({ fromYm: null, toYm: null });
    expect(toRelinkRequest(form({ fromYm: '202413' }), READY)).toBeNull();
    expect(toRelinkRequest(form({ fromYm: '202412', toYm: '202401' }), READY)).toBeNull();
  });

  it('규칙 상태와 맞지 않는 목표·같은 대상 규칙 변경은 막는다', () => {
    const scopeRule = findScopeRule(RULES, '11680-9999', '101');
    const dong = { aptSeq: '11680-9999', scope: { kind: 'DONG' as const, aptDong: '101' } };
    expect(
      toRelinkRequest(form({ ...dong, type: 'RULE_APPLY', apartmentId: 1 }), {
        scopeRule,
        rulesReady: true,
      }),
    ).toBeNull();
    expect(
      relinkFormBlock(form({ ...dong, type: 'RULE_UPDATE', apartmentId: 3382 }), {
        scopeRule,
        rulesReady: true,
      })?.message,
    ).toBe('지금 규칙과 같은 아파트예요');
    expect(toRelinkRequest(form(), { scopeRule: null, rulesReady: false })).toBeNull();
  });

  it('사유 비었거나 500자 초과·동 31자는 막는다', () => {
    expect(toRelinkRequest(form({ reason: '  ' }), READY)).toBeNull();
    expect(toRelinkRequest(form({ reason: 'a'.repeat(501) }), READY)).toBeNull();
    expect(
      toRelinkRequest(form({ scope: { kind: 'DONG', aptDong: '1'.repeat(31) } }), READY),
    ).toBeNull();
  });
});

describe('미리보기 키·실행 가능', () => {
  const preview: RelinkPreview = {
    operation: 'REMATCH',
    aptSeq: '11680-9001',
    aptDong: '',
    fromYm: null,
    toYm: null,
    targetTransactions: 10,
    changes: [],
    unchangedCount: 10,
    detachCount: 0,
    detachReasons: {},
    pendingRecoverable: 0,
    skippedNoSource: 0,
    ruleDetachCount: 0,
    ruleId: null,
    ingestRunning: false,
  };

  it('사유만 바꾸면 같은 키, 범위·목표·기간이 바뀌면 다른 키', () => {
    const base = relinkPreviewKey(toRelinkRequest(form(), READY));
    expect(relinkPreviewKey(toRelinkRequest(form({ reason: '다른 사유' }), READY))).toBe(base);
    expect(relinkPreviewKey(toRelinkRequest(form({ fromYm: '202401' }), READY))).not.toBe(base);
    expect(
      relinkPreviewKey(toRelinkRequest(form({ scope: { kind: 'DONG', aptDong: '101' } }), READY)),
    ).not.toBe(base);
    expect(
      relinkPreviewKey(toRelinkRequest(form({ type: 'RULE_APPLY', apartmentId: 1 }), READY)),
    ).not.toBe(base);
    expect(relinkPreviewKey(null)).toBeNull();
  });

  it('실행 막는 이유', () => {
    const key = 'k';
    expect(
      executeBlock({ preview: null, previewKey: null, currentKey: key, executed: false }),
    ).toBe('NO_PREVIEW');
    expect(executeBlock({ preview, previewKey: key, currentKey: 'other', executed: false })).toBe(
      'INPUT_CHANGED',
    );
    expect(executeBlock({ preview, previewKey: key, currentKey: null, executed: false })).toBe(
      'INPUT_CHANGED',
    );
    expect(executeBlock({ preview, previewKey: key, currentKey: key, executed: true })).toBe(
      'EXECUTED',
    );
    expect(
      executeBlock({
        preview: { ...preview, ingestRunning: true },
        previewKey: key,
        currentKey: key,
        executed: false,
      }),
    ).toBe('INGEST_RUNNING');
    expect(
      executeBlock({
        preview: { ...preview, targetTransactions: 0 },
        previewKey: key,
        currentKey: key,
        executed: false,
      }),
    ).toBe('NOOP');
    expect(canExecute({ preview, previewKey: key, currentKey: key, executed: false })).toBe(true);
  });

  it('바뀔 것 없음: 규칙 적용·재판정에서 저장 거래·복구 결손이 모두 0', () => {
    const empty = { targetTransactions: 0, pendingRecoverable: 0 };
    expect(isNoopPreview({ operation: 'RULE_APPLY', ...empty })).toBe(true);
    expect(isNoopPreview({ operation: 'REMATCH', ...empty })).toBe(true);
    expect(
      isNoopPreview({ operation: 'RULE_APPLY', targetTransactions: 0, pendingRecoverable: 2 }),
    ).toBe(false);
    expect(isNoopPreview({ operation: 'RULE_RELEASE', ...empty })).toBe(false);
  });
});

describe('해제 요약·충돌 제안', () => {
  it('남은 결손 = 규칙 해제 − Σ 다시 붙은 수', () => {
    expect(
      summarizeRelease({ ruleDetached: 12, recoveredTo: [{ apartmentId: 2201, count: 4 }] }),
    ).toEqual({ ruleDetached: 12, recovered: 4, remainingDetached: 8, settled: true });
    expect(
      summarizeRelease(
        { ruleDetached: 12, recoveredTo: [{ apartmentId: 2201, count: 4 }] },
        { status: 'SUCCEEDED', recoveryDone: true },
      ),
    ).toEqual({ ruleDetached: 12, recovered: 4, remainingDetached: 8, settled: true });
    expect(
      summarizeRelease({ ruleDetached: 1, recoveredTo: [{ apartmentId: 1, count: 5 }] })
        .remainingDetached,
    ).toBe(0);
  });

  it('복구 단계 전(recoveredTo=null)이면 남은 결손을 정하지 않음', () => {
    expect(summarizeRelease({ ruleDetached: 3, recoveredTo: null })).toEqual({
      ruleDetached: 3,
      recovered: 0,
      remainingDetached: null,
      settled: false,
    });
    // 규칙 변경 커밋 뒤 실패: PARTIAL + 그때까지 counts(recoveredTo=null)
    expect(
      summarizeRelease({ ruleDetached: 12, recoveredTo: null }, { status: 'PARTIAL' }),
    ).toMatchObject({ remainingDetached: null, settled: false });
  });

  it('복구가 오류로 멈춘 PARTIAL·recoveryDone=false 는 recoveredTo 가 있어도 미확정', () => {
    const counts = { ruleDetached: 12, recoveredTo: [{ apartmentId: 2201, count: 4 }] };
    expect(summarizeRelease(counts, { status: 'PARTIAL' })).toMatchObject({
      recovered: 4,
      remainingDetached: null,
      settled: false,
    });
    expect(summarizeRelease(counts, { status: 'FAILED' }).settled).toBe(false);
    expect(summarizeRelease(counts, { status: 'RUNNING' }).settled).toBe(false);
    expect(summarizeRelease(counts, { recoveryDone: false }).settled).toBe(false);
  });

  it('MATCH_RULE_CONFLICT relinkRequest → 규칙 변경 #17, 사유 유지, 기간 버림', () => {
    const next = applyConflictSuggestion(
      form({ aptSeq: '11680-9999', type: 'REMATCH', fromYm: '202401', reason: '사유' }),
      {
        aptSeq: '11680-9999',
        aptDong: '',
        target: { type: 'RULE_UPDATE', ruleId: 17, apartmentId: 3382 },
      },
    );
    expect(next).toMatchObject({
      aptSeq: '11680-9999',
      scope: { kind: 'COMPLEX' },
      type: 'RULE_UPDATE',
      ruleId: 17,
      apartmentId: 3382,
      fromYm: '',
      reason: '사유',
    });
    expect(applyConflictSuggestion(form(), { target: {} })).toBeNull();
  });
});

describe('실행 뒤 목표 불일치 경고', () => {
  const available: RelinkTargetType[] = ['RULE_UPDATE', 'RULE_RELEASE', 'REMATCH'];
  const base = { rulesReady: true, type: 'RULE_APPLY' as RelinkTargetType, available };

  it('실행 전: 규칙 상태와 맞지 않는 목표면 경고', () => {
    expect(showTypeMismatch({ ...base, executed: false })).toBe(true);
  });

  it('실행 뒤(규칙 목록 재조회로 규칙이 생김)에는 경고하지 않음', () => {
    expect(showTypeMismatch({ ...base, executed: true })).toBe(false);
  });

  it('규칙 미수신·목표 없음·맞는 목표면 경고 없음', () => {
    expect(showTypeMismatch({ ...base, rulesReady: false, executed: false })).toBe(false);
    expect(showTypeMismatch({ ...base, type: null, executed: false })).toBe(false);
    expect(showTypeMismatch({ ...base, type: 'RULE_UPDATE', executed: false })).toBe(false);
  });
});

describe('넘어온 범위 태그', () => {
  it('같은 범위: 단지 전체끼리, 동은 trim 비교', () => {
    expect(isSameScope({ kind: 'COMPLEX' }, { kind: 'COMPLEX' })).toBe(true);
    expect(isSameScope({ kind: 'DONG', aptDong: '101' }, { kind: 'DONG', aptDong: ' 101 ' })).toBe(
      true,
    );
    expect(isSameScope({ kind: 'DONG', aptDong: '101' }, { kind: 'DONG', aptDong: '102' })).toBe(
      false,
    );
    expect(isSameScope({ kind: 'COMPLEX' }, { kind: 'DONG', aptDong: '' })).toBe(false);
    expect(isSameScope(undefined, { kind: 'COMPLEX' })).toBe(false);
    expect(isSameScope({ kind: 'COMPLEX' }, null)).toBe(false);
  });

  it('진입 aptSeq·범위와 지금 값이 모두 같을 때만 태그', () => {
    const scope: RelinkScopeChoice = { kind: 'DONG', aptDong: '101' };
    const entry = { aptSeq: '11680-9999', scope };
    expect(isPrefilledScope(entry, { aptSeq: '11680-9999', scope })).toBe(true);
    // 범위를 바꿈
    expect(
      isPrefilledScope(entry, { aptSeq: '11680-9999', scope: { kind: 'DONG', aptDong: '102' } }),
    ).toBe(false);
    expect(isPrefilledScope(entry, { aptSeq: '11680-9999', scope: { kind: 'COMPLEX' } })).toBe(
      false,
    );
    expect(isPrefilledScope(entry, { aptSeq: '11680-9999', scope: null })).toBe(false);
    // 다른 aptSeq 에서 같은 범위를 고름
    expect(isPrefilledScope(entry, { aptSeq: '11680-9001', scope })).toBe(false);
    // 범위 없이 넘어옴
    expect(isPrefilledScope({ aptSeq: '11680-9999' }, { aptSeq: '11680-9999', scope })).toBe(false);
  });
});

describe('현재 상태 표 조회 상태', () => {
  it('받은 값 없이 실패하면 빈 결과가 아니라 실패', () => {
    expect(fetchedTableState({ isLoading: false, isError: true, hasData: false })).toBe('error');
  });

  it('불러오는 중·받은 값 있음(재조회 실패 포함)·조회 안 함', () => {
    expect(fetchedTableState({ isLoading: true, isError: false, hasData: false })).toBe('loading');
    expect(fetchedTableState({ isLoading: false, isError: false, hasData: true })).toBe('ready');
    expect(fetchedTableState({ isLoading: false, isError: true, hasData: true })).toBe('ready');
    expect(fetchedTableState({ isLoading: false, isError: false, hasData: false })).toBe('ready');
  });
});
