import { describe, expect, it } from 'vitest';

import { SEOUL_DISTRICTS, findSeoulDistrictName } from '@/constants/seoulDistricts';

import {
  formatAdminId,
  formatCoordinate,
  formatDateTime,
  formatNumber,
  formatOptional,
} from './format';

describe('formatDateTime', () => {
  it('서울 시각 YYYY-MM-DD HH:mm', () => {
    expect(formatDateTime('2026-07-29T17:02:14.024423+09:00')).toBe('2026-07-29 17:02');
    // UTC 로 와도 서울 시각으로 바꾼다
    expect(formatDateTime('2026-10-26T15:30:00Z')).toBe('2026-10-27 00:30');
  });

  it('비었거나 잘못된 값은 —', () => {
    expect(formatDateTime(null)).toBe('—');
    expect(formatDateTime('not-a-date')).toBe('—');
  });
});

describe('formatNumber / formatOptional', () => {
  it('null 은 모름이고 0 은 0 이다', () => {
    expect(formatNumber(null)).toBe('모름');
    expect(formatNumber(undefined)).toBe('모름');
    expect(formatNumber(0)).toBe('0');
    expect(formatNumber(12345)).toBe('12,345');
    expect(formatNumber(null, '—')).toBe('—');
  });

  it('문자열 선택값', () => {
    expect(formatOptional(null)).toBe('모름');
    expect(formatOptional('  ')).toBe('모름');
    expect(formatOptional('2004-03')).toBe('2004-03');
  });

  it('관리자 id·좌표', () => {
    expect(formatAdminId(7)).toBe('관리자 #7');
    expect(formatAdminId(null)).toBe('—');
    expect(formatCoordinate(37.5616428685115)).toBe('37.561643');
  });
});

describe('SEOUL_DISTRICTS', () => {
  it('25개 구, 코드 중복 없음, 종로구로 시작해 강동구로 끝난다', () => {
    expect(SEOUL_DISTRICTS).toHaveLength(25);
    expect(new Set(SEOUL_DISTRICTS.map((d) => d.code)).size).toBe(25);
    expect(SEOUL_DISTRICTS[0]).toEqual({ code: '11110', name: '종로구' });
    expect(SEOUL_DISTRICTS[24]).toEqual({ code: '11740', name: '강동구' });
    expect(findSeoulDistrictName('11680')).toBe('강남구');
    expect(findSeoulDistrictName('41135')).toBeNull();
  });
});
