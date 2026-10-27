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
  groupFindings,
  groupStateTags,
  monthRange,
  needsDuplicateCheck,
  periodText,
  registerPrefill,
  resolveWorkspaceGroup,
  sourceMissingCount,
  summaryFromGroup,
} from './groupSummary';
import { toExclusionRequest } from './exclusionForm';
import { toMatchRuleRequest } from './linkForm';
import { makeGroup, makeKeySet, makeMatchKeyCompare } from './testFixtures';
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
      '지번·건축연도 없음',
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

describe('groupFindings', () => {
  const titles = (findings: ReturnType<typeof groupFindings>) => findings.map((f) => f.title);

  it('사유별로 다른 제목', () => {
    const findings = groupFindings(
      makeGroup({
        countsByReason: {
          REVIEW_REQUIRED: 3,
          AMBIGUOUS_MATCH: 2,
          INVALID_FIELD: 1,
          PARSE_ERROR: 1,
        },
        countsByDong: { '': 4, '101': 7, '102': 5 },
      }),
    );
    expect(findings.map((f) => f.kind)).toEqual([
      'REVIEW_REQUIRED',
      'AMBIGUOUS',
      'INVALID',
      'NO_DONG',
    ]);
    expect(titles(findings)).toEqual([
      '부분일치 확인 필요 3건',
      '후보 여러 개 2건',
      '원문 값 오류 2건',
      '동 정보 없는 결손 4건',
    ]);
    expect(findings[0].tone).toBe('warning');
  });

  it('중복 확인 NO_CANDIDATE → 미등재 의심 + 확정할 수 없어요', () => {
    const findings = groupFindings(notFoundGroup, {
      duplicate: { verdict: 'NO_CANDIDATE', candidates: [], kaptLoadFailures: [] },
    });
    const suspect = findings.find((f) => f.kind === 'NOT_LISTED_SUSPECT');
    expect(suspect?.title).toContain('미등재 의심');
    expect(suspect?.title).toContain('확정할 수 없어요');
    expect(suspect?.description).toContain('확정할 수 없어요');
  });

  it('중복 확인 KAPT_LOAD_FAILED → 빨강 K-apt 수집 실패', () => {
    const findings = groupFindings(notFoundGroup, {
      duplicate: {
        verdict: 'KAPT_LOAD_FAILED',
        candidates: [],
        kaptLoadFailures: [
          { kaptCode: 'A10027999', kaptName: null, reasonCode: 'GEOCODING_FAILED', gapId: 5 },
        ],
      },
    });
    const failed = findings.find((f) => f.kind === 'KAPT_LOAD_FAILED');
    expect(failed).toMatchObject({ tone: 'error', title: 'K-apt 수집 실패 단지와 같아요' });
    expect(findings.some((f) => f.kind === 'NOT_LISTED_SUSPECT')).toBe(false);
  });

  it('매처 후보가 있으면 중복 확인 판정을 쓰지 않는다', () => {
    const findings = groupFindings(makeGroup(), {
      duplicate: { verdict: 'NO_CANDIDATE', candidates: [], kaptLoadFailures: [] },
    });
    expect(findings.some((f) => f.kind === 'NOT_LISTED_SUSPECT')).toBe(false);
    expect(needsDuplicateCheck(makeGroup())).toBe(false);
    expect(needsDuplicateCheck(notFoundGroup)).toBe(true);
  });

  it('원문 미보관은 표본 기준을 밝힌다', () => {
    const findings = groupFindings(makeGroup(), {
      sourceMissing: { missing: 5, sampled: 100, total: 340 },
    });
    expect(findings.find((f) => f.kind === 'SOURCE_MISSING')?.title).toContain(
      '최근 결손 100건 중 보관된 원문이 없는 결손 5건',
    );
    const all = groupFindings(makeGroup(), {
      sourceMissing: { missing: 5, sampled: 12, total: 12 },
    });
    expect(all.find((f) => f.kind === 'SOURCE_MISSING')?.title).toBe(
      '원문 미보관 — 보관된 원문이 없는 결손 5건',
    );
  });

  it('sourceMissingCount 는 sourceRecordIds 가 빈 결손 수', () => {
    expect(
      sourceMissingCount([
        { sourceRecordIds: [] },
        { sourceRecordIds: [1] },
        { sourceRecordIds: [] },
      ]),
    ).toBe(2);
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

describe('후보 비교', () => {
  const detail = {
    id: 3383,
    complexCode: 'A1',
    name: '역삼미등록빌2차',
    address: '서울특별시 강남구 역삼로 314',
    dongName: '역삼동',
    legalDongCode: '1168010100',
    completionYearMonth: '2009-11',
    householdCount: 120,
  } as AdminApartmentDetail;

  it('같은 id 는 카드 하나, 출처 태그를 모은다', () => {
    const entries = collectCandidates({
      group: makeGroup({
        linkedApartments: [{ apartmentId: 3382, name: 'x', transactionCount: 2 }],
      }),
      duplicateCandidates: [
        { apartmentId: 4100, name: 'y', address: null, source: 'KAPT', matchedBy: 'NAME' },
      ],
      searchedId: 3383,
      registeredId: 4001,
    });
    expect(entries.map((e) => [e.apartmentId, e.origins])).toEqual([
      [3382, ['MATCHER', 'STORED']],
      [3383, ['MATCHER', 'SEARCH']],
      [4100, ['DUPLICATE']],
      [4001, ['REGISTERED']],
    ]);
    expect(entries[0].storedCount).toBe(2);
  });

  it('매처 후보 경고 BUILD_YEAR_GAP 이면 건축연도 행만 강조', () => {
    const [, entry] = collectCandidates({ group: makeGroup() });
    const rows = candidateCompareRows(makeGroup(), entry, detail);
    expect(rows.filter((row) => row.differs).map((row) => row.label)).toEqual([
      '건축연도/준공연월',
    ]);
    expect(rows.find((row) => row.label === '도로명 주소')?.left).toBe('강남구 역삼로 314');
    expect(rows.find((row) => row.label === '세대수')?.right).toBe('120');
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
    const [entry] = collectCandidates({ group });
    const rows = candidateCompareRows(group, entry, null);
    expect(rows.some((row) => row.differs)).toBe(false);
    expect(rows.some((row) => row.keyTone !== undefined)).toBe(false);
  });

  it('같은 값 아파트(SAME_KEY): 매처 후보 다음, 도로명 같음 → 법정동·단지명 같음 순, 저장 연결 앞', () => {
    const group = makeGroup({
      candidateApartmentIds: [3382],
      candidateWarnings: [],
      linkedApartments: [{ apartmentId: 9001, name: 'x', transactionCount: 1 }],
      matchKeyCompare: makeMatchKeyCompare({
        sameRoadApartmentIds: [4001, 3382],
        sameNameApartmentIds: [4002, 4001],
      }),
    });
    const entries = collectCandidates({ group, searchedId: 4100 });
    expect(entries.map((e) => [e.apartmentId, e.origins])).toEqual([
      [3382, ['MATCHER', 'SAME_KEY']],
      [4001, ['SAME_KEY']],
      [4002, ['SAME_KEY']],
      [9001, ['STORED']],
      [4100, ['SEARCH']],
    ]);
  });

  it('matchKeyCompare 가 없으면(옛 백엔드) SAME_KEY 출처도 없다', () => {
    const entries = collectCandidates({ group: makeGroup() });
    expect(entries.flatMap((e) => e.origins)).not.toContain('SAME_KEY');
  });

  it('원문 기준 값 ↔ 후보 matchKeys: 키 3행 색(도로명 초록), 배경 강조 없음', () => {
    const group = makeGroup({
      candidateApartmentIds: [],
      candidateWarnings: [],
      matchKeyCompare: makeMatchKeyCompare({ sameRoadApartmentIds: [4001] }),
    });
    const [entry] = collectCandidates({ group });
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
    expect(rows.find((row) => row.label === '도로명 주소')).toMatchObject({
      left: '강남구 언주로 320',
      right: '강남구 언주로 320',
      leftTooltip: '원래 값: 언주로 00320-00000',
    });
    expect(rows.some((row) => row.differs)).toBe(false);
  });

  it('검색으로 고른 후보는 강조가 없다', () => {
    const entries = collectCandidates({ group: makeGroup(), searchedId: 4100 });
    const rows = candidateCompareRows(makeGroup(), entries[2], detail);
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
