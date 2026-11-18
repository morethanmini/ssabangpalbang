import { describe, expect, it } from 'vitest';

import { readDetailFlash } from './detailFlash';

const warning = {
  code: 'MATCHING_MAY_CHANGE',
  affectedTransactions: 3,
  fromThisApartment: 1,
  fromOtherApartments: 2,
  withoutSource: 0,
  message: '',
};

describe('readDetailFlash', () => {
  it('안내·매칭 경고가 있으면 그대로 돌려준다', () => {
    expect(readDetailFlash({ notice: 'created', matchingWarning: warning })).toEqual({
      notice: 'created',
      matchingWarning: warning,
    });
    expect(readDetailFlash({ notice: 'converted' })).toEqual({ notice: 'converted' });
    expect(readDetailFlash({ matchingWarning: warning })).toEqual({ matchingWarning: warning });
  });

  it('비운 state(null)·빈 값·모르는 값이면 null — 새로고침·뒤로가기 뒤에는 다시 뜨지 않는다', () => {
    expect(readDetailFlash(null)).toBeNull();
    expect(readDetailFlash(undefined)).toBeNull();
    expect(readDetailFlash({})).toBeNull();
    expect(readDetailFlash({ notice: 'updated', matchingWarning: null })).toEqual({
      notice: 'updated',
    });
    expect(readDetailFlash({ notice: 'deleted' })).toBeNull();
    expect(readDetailFlash({ matchingWarning: 'x' })).toBeNull();
    expect(readDetailFlash('created')).toBeNull();
  });
});
