import { describe, expect, it } from 'vitest';

import {
  historyScopeText,
  historyTargetParts,
  parseHistoryFilters,
  parseHistoryId,
  resultFromHistory,
  toHistoryFilterSearch,
} from './relinkHistory';

describe('이력 목록 URL', () => {
  it('aptSeq·상태·페이지(1부터)', () => {
    const filters = parseHistoryFilters('?aptSeq=11680-9001&status=PARTIAL&page=2');
    expect(filters).toEqual({ aptSeq: '11680-9001', status: 'PARTIAL', page: 2 });
    expect(toHistoryFilterSearch(filters)).toBe('aptSeq=11680-9001&status=PARTIAL&page=2');
  });

  it('허용 밖 값은 무시', () => {
    expect(parseHistoryFilters('?status=DONE&page=0&aptSeq=123456789012345678901')).toEqual({
      page: 1,
    });
  });
});

describe('이력 id', () => {
  it.each(['abc', '0', '-1', '1.5', '', undefined, '12a'])('잘못된 id(%s)는 null', (value) => {
    expect(parseHistoryId(value)).toBeNull();
  });

  it('양의 정수', () => {
    expect(parseHistoryId('12')).toBe(12);
  });
});

describe('이력 표시', () => {
  it('범위: 단지 전체·전체 기간 / 동·기간', () => {
    expect(
      historyScopeText({
        operation: 'RULE_APPLY',
        aptSeq: '11680-9001',
        aptDong: '',
        scope: { aptSeq: '11680-9001', aptDong: '' },
      }),
    ).toBe('11680-9001 · 단지 전체 · 전체 기간');
    expect(
      historyScopeText({
        operation: 'REMATCH',
        aptSeq: '11680-9999',
        aptDong: '101',
        scope: { fromYm: '202401', toYm: '202412' },
      }),
    ).toBe('11680-9999 · 101동 · 202401 ~ 202412');
  });

  it('부분일치 전환 이력(aptSeq null)은 운영 범위로', () => {
    expect(
      historyScopeText({
        operation: 'NAME_PARTIAL_CONVERSION',
        aptSeq: null,
        aptDong: null,
        scope: { matchMethod: 'NAME_PARTIAL' },
      }),
    ).toBe('부분일치 저장 거래 전체');
  });

  it('대상: 아파트·규칙 id', () => {
    expect(
      historyTargetParts({
        target: { type: 'RULE_UPDATE', ruleId: 17, apartmentId: 3382 },
        ruleId: 17,
      }),
    ).toEqual({ apartmentId: 3382, ruleId: 17 });
    expect(historyTargetParts({ target: { type: 'REMATCH' }, ruleId: null })).toEqual({
      apartmentId: null,
      ruleId: null,
    });
    expect(
      historyTargetParts({ target: { type: 'RULE_APPLY', apartmentId: 1 }, ruleId: 30 }),
    ).toEqual({ apartmentId: 1, ruleId: 30 });
  });
});

describe('재시도 409 NOT_RETRYABLE 뒤 최신 이력 → 결과 카드', () => {
  it('다시 받은 이력의 상태·건수·규칙으로 결과를 만든다(이전 PARTIAL 대신 SUCCEEDED)', () => {
    const counts = {
      scanned: 20,
      relinked: 12,
      unchanged: 8,
      detached: 0,
      skippedNoSource: 0,
      ruleDetached: 0,
      recovery: null,
      recoveredTo: [],
    };
    expect(
      resultFromHistory({
        historyId: 31,
        operation: 'RULE_UPDATE',
        status: 'SUCCEEDED',
        counts,
        ruleId: 17,
      }),
    ).toEqual({ historyId: 31, operation: 'RULE_UPDATE', status: 'SUCCEEDED', counts, ruleId: 17 });
  });
});
