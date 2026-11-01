import { describe, expect, it } from 'vitest';

import {
  delta,
  failureCount,
  fallbackCount,
  formatMs,
  formatNumber,
  label,
  previousPeriod,
  ratio,
  resultSource,
  shortDetail,
  STATUS_LABEL,
} from './aiRunsModel';
import { RUN, SUMMARY } from './aiRunsFixtures';

describe('resultSource', () => {
  it('AI 결과를 채택하고 폴백이 없으면 AI', () => {
    expect(resultSource(RUN)).toBe('AI');
  });
  it('채택했지만 폴백 단계가 있으면 일부 AI+기본', () => {
    expect(resultSource({ ...RUN, fallbackTier: 'CATALOG' })).toBe('일부 AI+기본');
  });
  it('AI 호출 후 채택하지 않으면 기본만(AI 호출 후 폴백), 호출 안 했으면 기본만(AI 미호출)', () => {
    expect(resultSource({ ...RUN, resultAdopted: false, fallbackTier: 'HARDCODED' })).toBe(
      '기본만(AI 호출 후 폴백)',
    );
    expect(
      resultSource({
        ...RUN,
        aiCalled: false,
        resultAdopted: false,
        fallbackTier: 'DETERMINISTIC',
      }),
    ).toBe('기본만(AI 미호출)');
  });
  it('최종 실패는 실패로, INCOMPLETE·진행 중은 결과 알 수 없음으로 둔다', () => {
    expect(resultSource({ ...RUN, status: 'FAILED', resultAdopted: false })).toBe('최종 실패');
    expect(resultSource({ ...RUN, recordState: 'INCOMPLETE', status: 'IN_PROGRESS' })).toBe(
      '결과 알 수 없음',
    );
    expect(resultSource({ ...RUN, recordState: 'IN_PROGRESS' })).toBe('결과 알 수 없음');
  });
  it('채택·폴백 기록이 없으면 unknown(성공으로 만들지 않는다)', () => {
    expect(resultSource({ ...RUN, resultAdopted: null })).toBe('unknown');
    expect(resultSource({ ...RUN, fallbackTier: null })).toBe('unknown');
  });
});

describe('미측정 표기', () => {
  it('null은 0이 아니라 미측정이다', () => {
    expect(formatMs(null)).toBe('미측정');
    expect(formatNumber(null)).toBe('미측정');
    expect(formatMs(0)).toBe('0ms');
    expect(formatMs(1530)).toBe('1.5초');
  });
  it('모르는 코드는 그대로, null은 unknown', () => {
    expect(label(STATUS_LABEL, 'SUCCEEDED')).toBe('성공');
    expect(label(STATUS_LABEL, 'NEW_STATUS')).toBe('NEW_STATUS');
    expect(label(STATUS_LABEL, null)).toBe('unknown');
  });
});

describe('비율·비교 기간', () => {
  it('실패·폴백 건수와 비율(분모 0이면 계산 안 함)', () => {
    expect(failureCount(SUMMARY)).toBe(2);
    expect(fallbackCount(SUMMARY)).toBe(3);
    expect(ratio(3, 10)).toBe('30.0%');
    expect(ratio(1, 0)).toBe('-');
  });
  it('직전 기간은 같은 길이이고 이번 기간과 겹치지 않는다', () => {
    const prev = previousPeriod({
      from: '2026-10-25T00:00:00.000Z',
      to: '2026-11-01T00:00:00.000Z',
    });
    expect(prev).toEqual({ from: '2026-10-17T23:59:59.999Z', to: '2026-10-24T23:59:59.999Z' });
    expect(() =>
      previousPeriod({ from: '2026-11-02T00:00:00Z', to: '2026-11-01T00:00:00Z' }),
    ).toThrow();
  });
  it('비교 기간 데이터가 없으면 비교 불가', () => {
    expect(delta(5, null)).toBe('비교 불가');
    expect(delta(5, 5)).toBe('변화 없음');
    expect(delta(5, 2)).toBe('+3');
    expect(delta(2, 5)).toBe('-3');
  });
  it('이벤트 상세는 길이를 제한한다', () => {
    expect(shortDetail('a'.repeat(200), 10)).toBe(`${'a'.repeat(10)}…`);
    expect(shortDetail(null)).toBe('');
  });
});
