import { describe, expect, it } from 'vitest';

import {
  KakaoLoadError,
  kakaoLoadFailureOf,
  kakaoSdkUrl,
  readKakaoMapKey,
} from './kakaoMapsLoader';

describe('readKakaoMapKey', () => {
  it('비었거나 공백뿐이면 null', () => {
    expect(readKakaoMapKey({})).toBeNull();
    expect(readKakaoMapKey({ VITE_KAKAO_MAP_APP_KEY: undefined })).toBeNull();
    expect(readKakaoMapKey({ VITE_KAKAO_MAP_APP_KEY: '' })).toBeNull();
    expect(readKakaoMapKey({ VITE_KAKAO_MAP_APP_KEY: '  ' })).toBeNull();
  });

  it('앞뒤 공백을 지운 값', () => {
    expect(readKakaoMapKey({ VITE_KAKAO_MAP_APP_KEY: ' abc ' })).toBe('abc');
  });
});

describe('kakaoSdkUrl', () => {
  it('services 라이브러리·autoload=false, 키는 인코딩', () => {
    expect(kakaoSdkUrl('ab c')).toBe(
      'https://dapi.kakao.com/v2/maps/sdk.js?appkey=ab%20c&libraries=services&autoload=false',
    );
    expect(kakaoSdkUrl('a&b=c')).toBe(
      'https://dapi.kakao.com/v2/maps/sdk.js?appkey=a%26b%3Dc&libraries=services&autoload=false',
    );
  });
});

describe('kakaoLoadFailureOf', () => {
  it('로더 오류면 사유, 그 밖은 SCRIPT_ERROR', () => {
    expect(kakaoLoadFailureOf(new KakaoLoadError('TIMEOUT'))).toBe('TIMEOUT');
    expect(kakaoLoadFailureOf(new Error('x'))).toBe('SCRIPT_ERROR');
  });
});
