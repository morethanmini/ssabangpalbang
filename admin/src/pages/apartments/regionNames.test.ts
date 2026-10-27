import { describe, expect, it } from 'vitest';

import { deriveRegionNames, pickCandidateAddress } from './regionNames';

describe('deriveRegionNames', () => {
  it('법정동코드 앞 5자리로 서울 구를, 지번 주소로 법정동을 채운다', () => {
    expect(
      deriveRegionNames({
        legalDongCode: '1168010300',
        jibunAddress: '서울 강남구 개포동 1234',
        roadAddress: '서울 강남구 개포로 123',
      }),
    ).toEqual({ districtName: '강남구', dongName: '개포동' });
  });

  it('"가"·"리"로 끝나는 법정동도 고른다', () => {
    expect(
      deriveRegionNames({
        legalDongCode: '1114010300',
        jibunAddress: '서울 중구 을지로3가 1-1',
        roadAddress: null,
      }),
    ).toEqual({ districtName: '중구', dongName: '을지로3가' });
    expect(
      deriveRegionNames({
        legalDongCode: null,
        jibunAddress: '경기 양평군 양평읍 양근리 100',
        roadAddress: null,
      }),
    ).toEqual({ districtName: '양평군', dongName: '양근리' });
  });

  it('서울 밖 코드면 주소 토큰으로 시군구를 추정한다(시+구는 구)', () => {
    expect(
      deriveRegionNames({
        legalDongCode: '4113510900',
        jibunAddress: '경기 성남시 분당구 정자동 1',
        roadAddress: null,
      }),
    ).toEqual({ districtName: '분당구', dongName: '정자동' });
  });

  it('지번 주소가 없으면 법정동은 null, 시군구는 코드·도로명으로', () => {
    expect(
      deriveRegionNames({
        legalDongCode: null,
        jibunAddress: null,
        roadAddress: '서울 강동구 상일로 152',
      }),
    ).toEqual({ districtName: '강동구', dongName: null });
  });
});

describe('pickCandidateAddress', () => {
  it('도로명 우선, 없으면 지번', () => {
    expect(
      pickCandidateAddress({
        roadAddress: '서울 강남구 개포로 123',
        jibunAddress: '서울 강남구 개포동 1',
      }),
    ).toBe('서울 강남구 개포로 123');
    expect(pickCandidateAddress({ roadAddress: null, jibunAddress: '서울 강남구 개포동 1' })).toBe(
      '서울 강남구 개포동 1',
    );
    expect(pickCandidateAddress({ roadAddress: '  ', jibunAddress: null })).toBe('');
  });
});
