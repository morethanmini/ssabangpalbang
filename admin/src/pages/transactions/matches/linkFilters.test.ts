import { describe, expect, it } from 'vitest';

import {
  QUICK_VIEWS,
  applyQuickView,
  buildLinkListUrl,
  hasLinkFilter,
  isQuickViewActive,
  parseLinkFilters,
  toLinkFilterSearch,
  toLinkListRequest,
  toSuspectRequest,
  updateLinkFilters,
  warningNeedsScopeHint,
} from './linkFilters';

describe('parseLinkFilters / toLinkListRequest', () => {
  it('URL 페이지(1부터) → API 페이지(0부터)', () => {
    const filters = parseLinkFilters('?districtCode=11680&reviewStatus=STALE&page=2');
    expect(toLinkListRequest(filters)).toEqual({
      districtCode: '11680',
      reviewStatus: 'STALE',
      page: 1,
      size: 20,
    });
  });

  it('허용 밖 값은 무시하고 요청에 넣지 않는다', () => {
    const filters = parseLinkFilters(
      '?reviewStatus=FOO&districtCode=abc&matchMethod=BAD&warning=X&sourceAvailable=yes&page=-1&matcherVersion=%3Cscript%3E',
    );
    expect(toLinkListRequest(filters)).toEqual({ page: 0, size: 20 });
    expect(hasLinkFilter(filters)).toBe(false);
  });

  it('서울 밖 시군구 코드·21자 aptSeq 는 무시', () => {
    const filters = parseLinkFilters('?districtCode=26110&aptSeq=123456789012345678901');
    expect(filters.districtCode).toBeUndefined();
    expect(filters.aptSeq).toBeUndefined();
  });

  it('모든 필터 → URL 동기화(순서 고정)', () => {
    const filters = parseLinkFilters(
      '?page=2&sourceAvailable=false&warning=BUILD_YEAR_GAP&reviewStatus=UNREVIEWED&matcherVersion=match-v1&matchMethod=NAME&districtCode=11680',
    );
    expect(toLinkFilterSearch(filters)).toBe(
      'districtCode=11680&matchMethod=NAME&matcherVersion=match-v1&reviewStatus=UNREVIEWED&warning=BUILD_YEAR_GAP&sourceAvailable=false&page=2',
    );
    expect(toLinkListRequest(filters)).toEqual({
      districtCode: '11680',
      matchMethod: 'NAME',
      matcherVersion: 'match-v1',
      reviewStatus: 'UNREVIEWED',
      warning: 'BUILD_YEAR_GAP',
      sourceAvailable: false,
      page: 1,
      size: 20,
    });
  });

  it('sourceAvailable=true 도 그대로 보낸다', () => {
    expect(toLinkListRequest(parseLinkFilters('?sourceAvailable=true')).sourceAvailable).toBe(true);
  });
});

describe('의심 연결 구역', () => {
  it('지금 필터에서 경고만 MULTIPLE_ROAD_CANDIDATES 로 바꾸고 자체 페이지를 쓴다', () => {
    const filters = parseLinkFilters(
      '?districtCode=11680&reviewStatus=UNREVIEWED&page=3&suspectPage=2',
    );
    expect(toSuspectRequest(filters)).toEqual({
      districtCode: '11680',
      reviewStatus: 'UNREVIEWED',
      warning: 'MULTIPLE_ROAD_CANDIDATES',
      page: 1,
      size: 10,
    });
  });

  it('본 목록이 같은 경고로 걸러져 있으면 구역을 숨긴다(null)', () => {
    expect(toSuspectRequest(parseLinkFilters('?warning=MULTIPLE_ROAD_CANDIDATES'))).toBeNull();
    expect(toSuspectRequest(parseLinkFilters('?warning=ADDRESS_MISMATCH'))?.warning).toBe(
      'MULTIPLE_ROAD_CANDIDATES',
    );
  });
});

describe('빠른 보기·필터 변경', () => {
  it('충돌 의심 빠른 보기는 warning 만 바꾸고 두 구역 페이지를 처음으로', () => {
    const filters = parseLinkFilters(
      '?districtCode=11680&warning=BUILD_YEAR_GAP&page=4&suspectPage=2',
    );
    const view = QUICK_VIEWS.find((item) => item.key === 'multipleRoad')!;
    const next = applyQuickView(filters, view);
    expect(toLinkFilterSearch(next)).toBe('districtCode=11680&warning=MULTIPLE_ROAD_CANDIDATES');
    expect(isQuickViewActive(next, view)).toBe(true);
  });

  it('빠른 보기 6개(주소·연도 차이, 미검수·재검토·보류)', () => {
    expect(QUICK_VIEWS.map((view) => `${view.field}=${view.value}`)).toEqual([
      'warning=MULTIPLE_ROAD_CANDIDATES',
      'warning=ADDRESS_MISMATCH',
      'warning=BUILD_YEAR_GAP',
      'reviewStatus=UNREVIEWED',
      'reviewStatus=STALE',
      'reviewStatus=ON_HOLD',
    ]);
  });

  it('상태 빠른 보기는 경고 필터를 건드리지 않는다', () => {
    const filters = parseLinkFilters('?warning=ADDRESS_MISMATCH');
    const next = applyQuickView(
      filters,
      QUICK_VIEWS.find((view) => view.key === 'stale')!,
    );
    expect(toLinkFilterSearch(next)).toBe('reviewStatus=STALE&warning=ADDRESS_MISMATCH');
  });

  it('필터를 비우면 키가 사라진다', () => {
    const filters = parseLinkFilters('?districtCode=11680&page=2');
    expect(toLinkFilterSearch(updateLinkFilters(filters, { districtCode: undefined }))).toBe('');
  });
});

describe('경고 필터 안내·목록 주소', () => {
  it('경고만 있고 시군구·aptSeq 가 없으면 안내', () => {
    expect(warningNeedsScopeHint({ warning: 'BUILD_YEAR_GAP' })).toBe(true);
    expect(warningNeedsScopeHint({ warning: 'BUILD_YEAR_GAP', districtCode: '11680' })).toBe(false);
    expect(warningNeedsScopeHint({ warning: 'BUILD_YEAR_GAP', aptSeq: '11680-9999' })).toBe(false);
    expect(warningNeedsScopeHint({})).toBe(false);
  });

  it('225 "저장 거래 연결 보기" → 검수 목록', () => {
    expect(buildLinkListUrl({ aptSeq: '11680-9999' })).toBe(
      '/transactions/matches?aptSeq=11680-9999',
    );
    expect(buildLinkListUrl()).toBe('/transactions/matches');
  });
});
