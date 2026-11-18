import { describe, expect, it } from 'vitest';

import {
  buildApartmentRegisterUrl,
  buildReturnUrl,
  classifyReturnTo,
  parseApartmentRegisterParams,
  parseLinkApartmentId,
  sanitizeReturnTo,
} from './registerLink';

const ENTRY_SEARCH =
  '?returnTo=%2Ftransactions%2Funmatched%3FaptSeq%3D11680-9999&name=%EC%97%AD%EC%82%BC%EB%AF%B8%EB%93%B1%EB%A1%9D%EB%B9%8C&address=%EC%97%AD%EC%82%BC%EB%A1%9C%20314&legalDongCode=1168010100&aptSeq=11680-9999';

describe('sanitizeReturnTo', () => {
  it('/transactions/ 내부 경로만 허용한다', () => {
    expect(sanitizeReturnTo('/transactions/unmatched?aptSeq=11680-9999')).toBe(
      '/transactions/unmatched?aptSeq=11680-9999',
    );
  });

  it.each([
    'https://evil.example',
    '//evil',
    '//evil.example/transactions/',
    '/apartments',
    '/admin/transactions/unmatched',
    '/transactions\\evil',
    '/transactions//evil',
    '/transactions/../apartments',
    'javascript:alert(1)',
    '',
    null,
    undefined,
  ])('%s 는 거부', (value) => {
    expect(sanitizeReturnTo(value)).toBeNull();
  });
});

describe('parseApartmentRegisterParams', () => {
  it('225 진입 주소를 미리 채움·복귀 주소로 푼다', () => {
    expect(parseApartmentRegisterParams(ENTRY_SEARCH)).toEqual({
      prefill: {
        name: '역삼미등록빌',
        address: '역삼로 314',
        legalDongCode: '1168010100',
        aptSeq: '11680-9999',
      },
      returnTo: '/transactions/unmatched?aptSeq=11680-9999',
    });
  });

  it('잘못된 법정동코드·허용 밖 returnTo 는 무시하고 길이 초과는 자른다', () => {
    const params = new URLSearchParams({
      returnTo: 'https://evil.example',
      legalDongCode: '11680101',
      name: '가'.repeat(250),
      aptSeq: '1'.repeat(30),
    });
    const parsed = parseApartmentRegisterParams(`?${params}`);
    expect(parsed.returnTo).toBeNull();
    expect(parsed.prefill.legalDongCode).toBeUndefined();
    expect(parsed.prefill.name).toHaveLength(200);
    expect(parsed.prefill.aptSeq).toHaveLength(20);
  });

  it('빈 쿼리는 빈 미리 채움', () => {
    expect(parseApartmentRegisterParams('')).toEqual({ prefill: {}, returnTo: null });
  });
});

describe('buildApartmentRegisterUrl', () => {
  it('빈 값은 빼고 인코딩한다(parse 와 왕복)', () => {
    const url = buildApartmentRegisterUrl(
      {
        name: '역삼미등록빌',
        address: '역삼로 314',
        legalDongCode: '1168010100',
        aptSeq: '11680-9999',
        dongName: '',
      },
      '/transactions/unmatched?aptSeq=11680-9999',
    );
    expect(url.startsWith('/apartments/new?')).toBe(true);
    expect(url).not.toContain('dongName');
    expect(parseApartmentRegisterParams(url.slice(url.indexOf('?')))).toEqual(
      parseApartmentRegisterParams(ENTRY_SEARCH),
    );
  });

  it('미리 채움이 없으면 쿼리 없이, 허용 밖 returnTo 는 싣지 않는다', () => {
    expect(buildApartmentRegisterUrl({})).toBe('/apartments/new');
    expect(buildApartmentRegisterUrl({}, '//evil')).toBe('/apartments/new');
  });
});

describe('buildReturnUrl / parseLinkApartmentId', () => {
  it('기존 쿼리를 유지하고 linkApartmentId 를 붙인다', () => {
    expect(buildReturnUrl('/transactions/unmatched?aptSeq=11680-9999', 4001)).toBe(
      '/transactions/unmatched?aptSeq=11680-9999&linkApartmentId=4001',
    );
  });

  it('이미 있으면 교체한다', () => {
    expect(buildReturnUrl('/transactions/unmatched?linkApartmentId=1&aptSeq=1', 1201)).toBe(
      '/transactions/unmatched?linkApartmentId=1201&aptSeq=1',
    );
  });

  it('양의 정수만 읽는다', () => {
    expect(parseLinkApartmentId('?aptSeq=1&linkApartmentId=4001')).toBe(4001);
    expect(parseLinkApartmentId('?linkApartmentId=0')).toBeNull();
    expect(parseLinkApartmentId('?linkApartmentId=abc')).toBeNull();
    expect(parseLinkApartmentId('')).toBeNull();
  });
});

describe('classifyReturnTo', () => {
  it('225 미매칭·227 검수/재연결 경로를 고른다', () => {
    expect(classifyReturnTo('/transactions/unmatched')).toBe('UNMATCHED');
    expect(classifyReturnTo('/transactions/unmatched?aptSeq=11680-9999')).toBe('UNMATCHED');
    expect(classifyReturnTo('/transactions/matches')).toBe('LINK_REVIEW');
    expect(
      classifyReturnTo(
        '/transactions/matches/relink?aptSeq=11680-9001&apartmentId=2202&from=review',
      ),
    ).toBe('LINK_REVIEW');
    expect(
      classifyReturnTo('/transactions/matches/links/11680-9001?aptDong=&apartmentId=501'),
    ).toBe('LINK_REVIEW');
  });

  it('접두만 같은 다른 경로·모르는 경로는 OTHER(중립 문구)', () => {
    expect(classifyReturnTo('/transactions/unmatchedX')).toBe('OTHER');
    expect(classifyReturnTo('/transactions/matches-old')).toBe('OTHER');
    expect(classifyReturnTo('/transactions/gaps?x=/transactions/matches')).toBe('OTHER');
  });

  it('227 재연결 화면이 만든 등록 URL 을 읽으면 검수·재연결 화면으로 돌아간다', () => {
    const relinkUrl = '/transactions/matches/relink?aptSeq=11680-9001&scope=COMPLEX&from=review';
    const url = buildApartmentRegisterUrl(
      { name: '원문단지', address: '서울특별시 강남구 역삼로 1', aptSeq: '11680-9001' },
      relinkUrl,
    );
    const { returnTo } = parseApartmentRegisterParams(url.slice(url.indexOf('?')));
    expect(returnTo).toBe(relinkUrl);
    expect(classifyReturnTo(returnTo!)).toBe('LINK_REVIEW');
    expect(buildReturnUrl(returnTo!, 4001)).toBe(`${relinkUrl}&linkApartmentId=4001`);
  });
});
