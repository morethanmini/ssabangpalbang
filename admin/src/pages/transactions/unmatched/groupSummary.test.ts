import { describe, expect, it } from 'vitest';

import type { AdminApartmentDetail } from '@/api/apartments';
import {
  buildApartmentRegisterUrl,
  parseApartmentRegisterParams,
} from '@/pages/apartments/registerLink';

import {
  candidateCompareRows,
  collectCandidates,
  dongOptions,
  dongText,
  duplicateCheckInput,
  groupStateTags,
  monthRange,
  needsDuplicateCheck,
  periodText,
  registerPrefill,
  resolveWorkspaceGroup,
  summaryFromGroup,
} from './groupSummary';
import { toExclusionRequest } from './exclusionForm';
import { toMatchRuleRequest } from './linkForm';
import {
  makeDeungchonGroup,
  makeGeoCandidate,
  makeGroup,
  makeKeySet,
  makeMatchKeyCompare,
  makeRecommendation,
} from './testFixtures';
import { returnToFromLocation } from './unmatchedFilters';

const notFoundGroup = makeGroup({
  candidateApartmentIds: [],
  candidateWarnings: [],
  countsByReason: { APARTMENT_NOT_FOUND: 12 },
});

describe('동·기간', () => {
  const counts = { '': 4, '101': 7, '102': 5 };

  it('동 칸은 건수순, 동 없음은 맨 뒤', () => {
    expect(dongText(counts)).toBe('101 7 · 102 5 · 동 없음 4');
    expect(dongText(counts, 1)).toBe('101 7 외 2개');
    expect(dongText({})).toBe('—');
  });

  it('dongOptions 는 빈 키 제외, 건수↓', () => {
    expect(dongOptions(counts)).toEqual(['101', '102']);
    expect(dongOptions({ '2': 3, '10': 3, '1': 9 })).toEqual(['1', '2', '10']);
  });

  it('기간은 계약월 최소~최대', () => {
    expect(monthRange({ '202609': 6, '202608': 6 })).toEqual({ from: '202608', to: '202609' });
    expect(periodText({ '202608': 6, '202609': 6 })).toBe('2026-08 ~ 2026-09');
    expect(periodText({ '202608': 1 })).toBe('2026-08');
    expect(monthRange({ bad: 1 })).toBeNull();
  });

  it('요약은 서버 집계 그대로', () => {
    const summary = summaryFromGroup(makeGroup());
    expect(summary.districtName).toBe('강남구');
    expect(summary.roadAddress).toBe('역삼로 314');
    expect(summary.legalDong).toEqual({ code: '1168010100', name: '역삼동' });
    expect(summary.pendingGapCount).toBe(12);
  });
});

describe('groupStateTags', () => {
  it('규칙·저장 거래·분할 의심 태그', () => {
    const tags = groupStateTags(
      makeGroup({
        activeRules: [{ ruleId: 17, aptDong: '103', apartmentId: 3382, apartmentName: null }],
        storedTransactionCount: 2,
        linkedApartments: [{ apartmentId: 3382, name: '역삼미등록빌', transactionCount: 2 }],
        jibuns: [],
        buildYears: [],
      }),
    ).map((tag) => tag.label);
    expect(tags).toEqual([
      '규칙 있음 · 남은 결손 12',
      '저장 거래 2건',
      '분할 의심',
      '지번·준공연도 없음',
    ]);
  });

  it('규칙·저장 거래가 없으면 미처리, 후보 1개면 분할 의심 없음', () => {
    const tags = groupStateTags(
      makeGroup({ candidateApartmentIds: [3382], countsByDong: { '': 2 } }),
    ).map((tag) => tag.label);
    expect(tags).toEqual(['미처리', '동 정보 없음 2']);
  });

  it('부분일치 확인 필요 건수 태그', () => {
    const tags = groupStateTags(makeGroup({ countsByReason: { REVIEW_REQUIRED: 3 } }));
    expect(tags[0]).toMatchObject({ label: '부분일치 확인 필요 3', tone: 'warning' });
  });
});

describe('needsDuplicateCheck', () => {
  it('매처 후보가 없고 못 찾음 결손이 있을 때만 중복 확인', () => {
    expect(needsDuplicateCheck(makeGroup())).toBe(false);
    expect(needsDuplicateCheck(notFoundGroup)).toBe(true);
  });
});

describe('등록 prefill·중복 확인 입력', () => {
  it('duplicateCheckInput 은 구 이름 + 대표 도로명', () => {
    expect(
      duplicateCheckInput(
        makeGroup({ aptNames: ['역삼미등록빌'], candidateApartmentIds: [], candidateWarnings: [] }),
      ),
    ).toEqual({ name: '역삼미등록빌', address: '강남구 역삼로 314', legalDongCode: '1168010100' });
  });

  it('법정동이 없거나 주소가 없으면 null', () => {
    expect(duplicateCheckInput(makeGroup({ legalDongs: [] }))).toBeNull();
    expect(duplicateCheckInput(makeGroup({ roadAddresses: [], jibuns: [] }))).toBeNull();
  });

  it('도로명이 없으면 구 + 법정동 이름 + 지번', () => {
    expect(duplicateCheckInput(makeGroup({ roadAddresses: [] }))?.address).toBe(
      '강남구 역삼동 123-4',
    );
  });

  it('registerPrefill → 224 등록 URL 을 풀면 같은 값, returnTo 는 작업 화면', () => {
    const prefill = registerPrefill(makeGroup({ aptNames: ['역삼미등록빌'] }), '11680-9999');
    expect(prefill).toEqual({
      name: '역삼미등록빌',
      address: '강남구 역삼로 314',
      legalDongCode: '1168010100',
      dongName: '역삼동',
      aptSeq: '11680-9999',
    });
    const returnTo = returnToFromLocation(
      '/transactions/unmatched',
      '?aptSeq=11680-9999&scope=COMPLEX',
    );
    const url = buildApartmentRegisterUrl(prefill, returnTo ?? undefined);
    const parsed = parseApartmentRegisterParams(url.slice(url.indexOf('?')));
    expect(parsed.prefill).toEqual(prefill);
    expect(parsed.returnTo?.startsWith('/transactions/unmatched?')).toBe(true);
    expect(parsed.returnTo).toContain('aptSeq=11680-9999');
  });

  it('주소 재료가 없으면 address 생략', () => {
    const prefill = registerPrefill(makeGroup({ roadAddresses: [], jibuns: [] }), '11680-9999');
    expect(prefill.address).toBeUndefined();
  });
});

describe('후보 비교(거리 추천 Q4-B)', () => {
  const detail = {
    id: 4746,
    complexCode: 'A1',
    name: '등촌주공1단지',
    address: '서울특별시 강서구 등촌동 687',
    dongName: '등촌동',
    legalDongCode: '1150010300',
    completionYearMonth: '1994-11',
    householdCount: 120,
  } as AdminApartmentDetail;
  const deungchon = makeDeungchonGroup({
    matchKeyCompare: makeMatchKeyCompare({
      sameRoadApartmentIds: [9100],
      sameNameApartmentIds: [9101],
    }),
  });
  const geo = makeRecommendation().candidates;

  it('추천 행은 거리 추천뿐: 매처 후보·같은 값 아파트·저장 거래 연결 단지는 행이 없다', () => {
    const entries = collectCandidates({ group: deungchon, geo });
    expect(entries.map((e) => [e.apartmentId, e.origins])).toEqual([
      [2058, ['GEO']],
      [4746, ['GEO']],
    ]);
    const ids = entries.map((e) => e.apartmentId);
    for (const hidden of [9000, 9001, 9100, 9101]) expect(ids).not.toContain(hidden);
    expect(entries[0].geo?.distanceMeters).toBe(55);
    expect(entries[0].geo?.matcherCandidate).toBe(true);
  });

  it('candidateWarnings 경고는 거리 추천 행에 있는 단지에만 붙는다', () => {
    const entries = collectCandidates({ group: deungchon, geo, searchedId: 9000 });
    expect(entries.map((e) => [e.apartmentId, e.matcherWarning?.warnings ?? null])).toEqual([
      [2058, ['MULTIPLE_ROAD_CANDIDATES']],
      [4746, ['BUILD_YEAR_GAP', 'MULTIPLE_ROAD_CANDIDATES']],
      [9000, null],
    ]);
  });

  it('거리 추천이 비면(NOT_FOUND) 추천 행 0개, 검색 선택·방금 등록은 행으로 붙는다', () => {
    expect(collectCandidates({ group: deungchon, geo: [] })).toEqual([]);
    expect(collectCandidates({ group: deungchon })).toEqual([]);
    const entries = collectCandidates({ group: deungchon, searchedId: 9000, registeredId: 4001 });
    expect(entries.map((e) => [e.apartmentId, e.origins])).toEqual([
      [9000, ['SEARCH']],
      [4001, ['REGISTERED']],
    ]);
  });

  it('같은 id 는 한 행으로 합치고 출처를 모은다(거리 추천 → 검색 → 방금 등록)', () => {
    const entries = collectCandidates({
      group: deungchon,
      geo,
      searchedId: 4746,
      registeredId: 4746,
    });
    expect(entries.map((e) => [e.apartmentId, e.origins])).toEqual([
      [2058, ['GEO']],
      [4746, ['GEO', 'SEARCH', 'REGISTERED']],
    ]);
    expect(entries[1].geo?.rank).toBe(2);
  });

  it('거리 추천은 rank 순, 최대 3개', () => {
    const many = [
      makeGeoCandidate({ rank: 3, apartmentId: 3 }),
      makeGeoCandidate({ rank: 1, apartmentId: 1 }),
      makeGeoCandidate({ rank: 4, apartmentId: 4 }),
      makeGeoCandidate({ rank: 2, apartmentId: 2 }),
    ];
    expect(collectCandidates({ group: deungchon, geo: many }).map((e) => e.apartmentId)).toEqual([
      1, 2, 3,
    ]);
  });

  it('거리 추천 행의 매처 경고 BUILD_YEAR_GAP 이면 준공연도 행만 강조', () => {
    const [first, second] = collectCandidates({ group: deungchon, geo });
    const rows = candidateCompareRows(deungchon, second, detail);
    expect(rows.filter((row) => row.differs).map((row) => row.label)).toEqual(['준공연도']);
    expect(rows.find((row) => row.label === '세대수')?.right).toBe('120');
    expect(candidateCompareRows(deungchon, first, null).some((row) => row.differs)).toBe(false);
  });

  it('상세를 못 불렀으면 거리 추천 응답의 원래 단지명·주소·법정동·준공연도로 채운다', () => {
    const [entry] = collectCandidates({ group: deungchon, geo });
    const rows = candidateCompareRows(deungchon, entry, null);
    expect(rows.find((row) => row.label === '단지명')?.right).toBe('등촌주공2단지');
    expect(rows.find((row) => row.label === '도로명 주소')?.right).toBe(
      '서울특별시 강서구 등촌동 687',
    );
    expect(rows.find((row) => row.label === '법정동')?.right).toBe('등촌동 (1150010300)');
    expect(rows.find((row) => row.label === '준공연도')?.right).toBe('1994');
  });

  it('ADDRESS_MISMATCH 여도 키 행(도로명 주소·법정동)은 배경 강조하지 않는다', () => {
    const group = makeGroup({
      candidateWarnings: [
        {
          apartmentId: 3382,
          exists: true,
          apartmentName: 'a',
          address: 'b',
          completionYearMonth: null,
          warnings: ['ADDRESS_MISMATCH'],
        },
      ],
      candidateApartmentIds: [3382],
    });
    const [entry] = collectCandidates({
      group,
      geo: [makeGeoCandidate({ apartmentId: 3382 })],
    });
    const rows = candidateCompareRows(group, entry, null);
    expect(rows.some((row) => row.differs)).toBe(false);
    expect(rows.some((row) => row.keyTone !== undefined)).toBe(false);
  });

  it('원문 기준 값 ↔ 후보 matchKeys: 키 3행 색(도로명 초록), 배경 강조 없음', () => {
    const group = makeGroup({
      candidateApartmentIds: [],
      candidateWarnings: [],
      matchKeyCompare: makeMatchKeyCompare({ sameRoadApartmentIds: [4001] }),
    });
    const [entry] = collectCandidates({ group, searchedId: 4001 });
    const candidate = {
      id: 4001,
      complexCode: 'M1',
      name: '역삼상지',
      address: '서울특별시 강남구 언주로 320',
      dongName: '역삼동',
      legalDongCode: '1168010100',
      completionYearMonth: null,
      householdCount: null,
      matchKeys: makeKeySet(
        ['11680|언주로|320|0', '강남구 언주로 320', '서울특별시 강남구 언주로 320'],
        ['1168010100', '역삼동', '역삼동 (1168010100)'],
        ['역삼상지', '역삼상지', '역삼상지'],
      ),
      kaptAliases: [],
    } as unknown as AdminApartmentDetail;
    const rows = candidateCompareRows(group, entry, candidate);
    expect(rows.filter((row) => row.keyTone).map((row) => [row.label, row.keyTone])).toEqual([
      ['단지명', 'different'],
      ['도로명 주소', 'same'],
      ['법정동', 'same'],
    ]);
    // 글자는 원래 값(정제 값 아님), 툴팁은 비교한 정제 값
    expect(rows.find((row) => row.label === '도로명 주소')).toMatchObject({
      left: '강남구 역삼로 314',
      right: '서울특별시 강남구 언주로 320',
      leftTooltip: '비교한 정제 값: 강남구 언주로 320',
      rightTooltip: '비교한 정제 값: 강남구 언주로 320',
    });
    expect(rows.find((row) => row.label === '단지명')?.right).toBe('역삼상지');
    expect(rows.some((row) => row.differs)).toBe(false);
  });

  it('검색으로 고른 후보는 매처 후보여도 강조가 없다', () => {
    const entries = collectCandidates({ group: makeGroup(), searchedId: 3383 });
    const rows = candidateCompareRows(makeGroup(), entries[0], {
      ...detail,
      id: 3383,
    } as AdminApartmentDetail);
    expect(rows.some((row) => row.differs)).toBe(false);
  });
});

describe('작업 화면 묶음: 응답 aptSeq 확인(B1)', () => {
  const URL_APT_SEQ = '11500-2222';
  // aptSeq 필터를 모르는 서버는 쿼리를 무시하고 전체 1위 묶음(11680-9999)을 돌려줍니다
  const topGroup = makeGroup({ aptSeq: '11680-9999' });

  it('응답 묶음 aptSeq 가 화면 aptSeq 와 같으면 그 묶음을 쓴다(앞뒤 공백 무시)', () => {
    const own = makeGroup({ aptSeq: URL_APT_SEQ });
    expect(resolveWorkspaceGroup([own], URL_APT_SEQ)).toEqual({ kind: 'found', group: own });
    expect(resolveWorkspaceGroup([own], ` ${URL_APT_SEQ} `).kind).toBe('found');
  });

  it('0행이면 empty(남은 결손 없음)', () => {
    expect(resolveWorkspaceGroup([], URL_APT_SEQ)).toEqual({ kind: 'empty' });
    expect(resolveWorkspaceGroup(undefined, URL_APT_SEQ)).toEqual({ kind: 'empty' });
  });

  it('필터를 모르는 서버가 다른 aptSeq 묶음을 주면 mismatch 이고 묶음을 넘기지 않는다', () => {
    const state = resolveWorkspaceGroup([topGroup], URL_APT_SEQ);
    expect(state).toEqual({ kind: 'mismatch', receivedAptSeq: '11680-9999' });
    expect('group' in state).toBe(false);
  });

  it('서버로 보내는 aptSeq 는 응답 묶음이 아니라 화면 aptSeq 로 만든다', () => {
    // 같은 묶음 데이터(다른 aptSeq)를 넣어도 요청 aptSeq 는 화면 값입니다
    expect(registerPrefill(topGroup, URL_APT_SEQ).aptSeq).toBe(URL_APT_SEQ);
    const rule = toMatchRuleRequest(URL_APT_SEQ, { kind: 'COMPLEX' }, 3382);
    expect(rule.ok && rule.request.aptSeq).toBe(URL_APT_SEQ);
    const exclusion = toExclusionRequest({
      kind: 'COMPLEX',
      aptSeq: URL_APT_SEQ,
      scope: { kind: 'DONG', aptDong: '101' },
      reason: '사유',
    });
    expect(exclusion.ok && exclusion.request).toEqual({
      scope: 'COMPLEX',
      aptSeq: URL_APT_SEQ,
      aptDong: '101',
      reason: '사유',
    });
  });
});
