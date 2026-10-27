import { describe, expect, it } from 'vitest';

import {
  buildApartmentRegisterUrl,
  parseApartmentRegisterParams,
} from '@/pages/apartments/registerLink';

import {
  UNMATCHED_QUICK_VIEWS,
  exclusionListUrl,
  gapPeriodErrors,
  groupRank,
  listUrl,
  parseExclusionParams,
  parseUnmatchedParams,
  returnToFromLocation,
  toGroupRequest,
  toReviewRequest,
  toUnmatchedSearch,
  updateListState,
  workspaceUrl,
} from './unmatchedFilters';

describe('parseUnmatchedParams', () => {
  it('목록 필터·페이지를 읽고 API 요청은 0부터다', () => {
    const params = parseUnmatchedParams('?districtCode=11680&reasonCode=AMBIGUOUS_MATCH&page=2');
    expect(params.list).toEqual({
      districtCode: '11680',
      reasonCode: 'AMBIGUOUS_MATCH',
      page: 2,
      reviewPage: 1,
    });
    expect(params.aptSeq).toBeNull();
    expect(params.aptSeqInvalid).toBe(false);
    expect(toGroupRequest(params.list)).toEqual({
      districtCode: '11680',
      reasonCode: 'AMBIGUOUS_MATCH',
      page: 1,
      size: 20,
    });
  });

  it('허용 밖 값은 무시하고 요청에 넣지 않는다', () => {
    const params = parseUnmatchedParams('?reasonCode=FOO&districtCode=abc&page=0');
    expect(params.list).toEqual({ page: 1, reviewPage: 1 });
    expect(toGroupRequest(params.list)).toEqual({ page: 0, size: 20 });
    expect(parseUnmatchedParams('?districtCode=26110').list.districtCode).toBeUndefined();
    expect(parseUnmatchedParams('?page=-1').list.page).toBe(1);
  });

  it('aptSeq 는 1~20자(trim)만 작업 화면, 그 밖은 invalid', () => {
    expect(parseUnmatchedParams('?aptSeq=%2011680-9999%20').aptSeq).toBe('11680-9999');
    const long = parseUnmatchedParams(`?aptSeq=${'1'.repeat(21)}`);
    expect(long.aptSeq).toBeNull();
    expect(long.aptSeqInvalid).toBe(true);
    expect(parseUnmatchedParams('?aptSeq=').aptSeqInvalid).toBe(true);
    expect(parseUnmatchedParams('?aptSeq=%20%20').aptSeqInvalid).toBe(true);
  });

  it('범위 복원: COMPLEX, DONG+동(≤30자)만', () => {
    expect(parseUnmatchedParams('?aptSeq=a&scope=COMPLEX').scope).toEqual({ kind: 'COMPLEX' });
    expect(parseUnmatchedParams('?aptSeq=a&scope=DONG&aptDong=101').scope).toEqual({
      kind: 'DONG',
      aptDong: '101',
    });
    expect(parseUnmatchedParams('?aptSeq=a&scope=DONG').scope).toBeNull();
    expect(parseUnmatchedParams(`?aptSeq=a&scope=DONG&aptDong=${'1'.repeat(31)}`).scope).toBeNull();
    expect(parseUnmatchedParams('?aptSeq=a&scope=ALL').scope).toBeNull();
  });
});

describe('URL 만들기', () => {
  it('목록 URL 은 순서 고정, 1페이지 생략', () => {
    expect(listUrl({ districtCode: '11680', reasonCode: 'AMBIGUOUS_MATCH', page: 2 })).toBe(
      '/transactions/unmatched?districtCode=11680&reasonCode=AMBIGUOUS_MATCH&page=2',
    );
    expect(listUrl({ page: 1 })).toBe('/transactions/unmatched');
  });

  it('작업 화면 URL 은 목록 조건 + aptSeq(+범위)', () => {
    expect(workspaceUrl({ districtCode: '11680', page: 2 }, '11680-9999')).toBe(
      '/transactions/unmatched?districtCode=11680&page=2&aptSeq=11680-9999',
    );
    expect(workspaceUrl({}, '11680-9999', { kind: 'DONG', aptDong: '101' })).toBe(
      '/transactions/unmatched?aptSeq=11680-9999&scope=DONG&aptDong=101',
    );
    expect(toUnmatchedSearch({ list: {}, scope: { kind: 'COMPLEX' } })).toBe('');
  });

  it('필터를 바꾸면 두 구역 모두 1페이지', () => {
    const next = updateListState(
      { districtCode: '11680', page: 3, reviewPage: 2 },
      { reasonCode: 'APARTMENT_NOT_FOUND' },
    );
    expect(next).toEqual({
      districtCode: '11680',
      reasonCode: 'APARTMENT_NOT_FOUND',
      page: 1,
      reviewPage: 1,
    });
    expect(updateListState(next, { districtCode: undefined })).toEqual({
      reasonCode: 'APARTMENT_NOT_FOUND',
      page: 1,
      reviewPage: 1,
    });
  });
});

describe('부분일치 확인 필요 구역', () => {
  it('같은 시군구 + REVIEW_REQUIRED, 자체 페이지·크기', () => {
    expect(toReviewRequest({ districtCode: '11680', page: 3, reviewPage: 2 })).toEqual({
      districtCode: '11680',
      reasonCode: 'REVIEW_REQUIRED',
      page: 1,
      size: 10,
    });
  });

  it('사유 필터가 있으면 구역을 숨긴다', () => {
    expect(toReviewRequest({ reasonCode: 'AMBIGUOUS_MATCH', page: 1, reviewPage: 1 })).toBeNull();
  });
});

describe('빠른 보기·순위', () => {
  it('빠른 보기는 사유 1개씩', () => {
    expect(UNMATCHED_QUICK_VIEWS.map((view) => view.reasonCode)).toEqual([
      'AMBIGUOUS_MATCH',
      'APARTMENT_NOT_FOUND',
      'INVALID_FIELD',
    ]);
  });

  it('2페이지(size 20) 첫 세 행 순위는 21·22·23', () => {
    expect([0, 1, 2].map((index) => groupRank(2, 20, index))).toEqual([21, 22, 23]);
    expect(groupRank(1, 20, 0)).toBe(1);
  });
});

describe('returnTo', () => {
  it('linkApartmentId 를 빼고 sanitizeReturnTo 를 통과한다', () => {
    expect(
      returnToFromLocation(
        '/transactions/unmatched',
        '?districtCode=11680&aptSeq=11680-9999&scope=COMPLEX&linkApartmentId=4001',
      ),
    ).toBe('/transactions/unmatched?districtCode=11680&aptSeq=11680-9999&scope=COMPLEX');
    expect(returnToFromLocation('/apartments', '')).toBeNull();
  });

  it('224 등록 URL 로 넘긴 returnTo 가 그대로 돌아온다', () => {
    const returnTo = returnToFromLocation(
      '/transactions/unmatched',
      '?aptSeq=11680-9999&scope=COMPLEX',
    );
    const url = buildApartmentRegisterUrl({ name: '역삼미등록빌' }, returnTo ?? undefined);
    const parsed = parseApartmentRegisterParams(url.slice(url.indexOf('?')));
    expect(parsed.returnTo).toBe('/transactions/unmatched?aptSeq=11680-9999&scope=COMPLEX');
  });
});

describe('제외 목록 URL', () => {
  it('aptSeq·includeDeleted 를 읽고 쓴다', () => {
    expect(parseExclusionParams('?aptSeq=11680-9999&includeDeleted=true')).toEqual({
      aptSeq: '11680-9999',
      includeDeleted: true,
    });
    expect(parseExclusionParams('?includeDeleted=yes')).toEqual({ includeDeleted: false });
    expect(exclusionListUrl({ aptSeq: '11680-9999', includeDeleted: true })).toBe(
      '/transactions/unmatched/exclusions?aptSeq=11680-9999&includeDeleted=true',
    );
    expect(exclusionListUrl()).toBe('/transactions/unmatched/exclusions');
  });
});

describe('gapPeriodErrors', () => {
  it('비우면 조건 없음, 형식 오류·From>To 는 막는다', () => {
    expect(gapPeriodErrors('', '')).toEqual({});
    expect(gapPeriodErrors('202608', '202609')).toEqual({});
    expect(gapPeriodErrors('2026-08', '')).toEqual({ fromYm: 'YYYYMM' });
    expect(gapPeriodErrors('', '202613')).toEqual({ toYm: 'YYYYMM' });
    expect(gapPeriodErrors('202609', '202608')).toEqual({ fromYm: '시작 > 끝' });
  });
});
