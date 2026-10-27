import { describe, expect, it } from 'vitest';

import {
  currentYearMonth,
  defaultRecollect,
  hasRecollectErrors,
  toRecollectRequest,
  validateRecollect,
} from './recollectForm';
import { makeGroup } from './testFixtures';

// 2026-10-27 12:00 Asia/Seoul
const NOW = new Date('2026-10-27T03:00:00Z');

describe('재수집 입력', () => {
  it('현재 월은 서울 기준', () => {
    expect(currentYearMonth(NOW)).toBe('202610');
    // UTC 로는 9월 30일 16시지만 서울은 10월 1일
    expect(currentYearMonth(new Date('2026-09-30T16:00:00Z'))).toBe('202610');
  });

  it('기본값은 묶음 시군구·계약월 범위이고 본문이 그대로다', () => {
    const input = defaultRecollect(makeGroup(), NOW);
    expect(input).toEqual({ lawdCodes: ['11680'], fromYm: '202608', toYm: '202609' });
    expect(hasRecollectErrors(validateRecollect(input, NOW))).toBe(false);
    expect(toRecollectRequest(input)).toEqual({
      lawdCodes: ['11680'],
      fromYm: '202608',
      toYm: '202609',
    });
  });

  it('서울 25구 밖 시군구는 기본값에서 빠지고, 계약월이 없으면 현재 월', () => {
    expect(
      defaultRecollect(makeGroup({ sigunguCodes: ['26110'], countsByMonth: {} }), NOW),
    ).toEqual({
      lawdCodes: [],
      fromYm: '202610',
      toYm: '202610',
    });
  });

  it('200512·From>To·미래 월·형식 오류·시군구 없음은 막는다', () => {
    const base = { lawdCodes: ['11680'], fromYm: '202608', toYm: '202609' };
    expect(validateRecollect({ ...base, fromYm: '200512' }, NOW).fromYm).toBeDefined();
    expect(
      validateRecollect({ ...base, fromYm: '202609', toYm: '202608' }, NOW).fromYm,
    ).toBeDefined();
    expect(validateRecollect({ ...base, toYm: '202611' }, NOW).toYm).toBeDefined();
    expect(validateRecollect({ ...base, fromYm: '2026-08' }, NOW).fromYm).toBeDefined();
    expect(validateRecollect({ ...base, fromYm: '202613' }, NOW).fromYm).toBeDefined();
    expect(validateRecollect({ ...base, lawdCodes: [] }, NOW).lawdCodes).toBeDefined();
    expect(validateRecollect({ ...base, lawdCodes: ['26110'] }, NOW).lawdCodes).toBeDefined();
    expect(validateRecollect({ ...base, fromYm: '200601', toYm: '202610' }, NOW)).toEqual({});
  });

  it('중복 시군구는 한 번만 보낸다', () => {
    expect(
      toRecollectRequest({ lawdCodes: ['11680', '11680'], fromYm: ' 202608', toYm: '202609 ' }),
    ).toEqual({ lawdCodes: ['11680'], fromYm: '202608', toYm: '202609' });
  });
});
