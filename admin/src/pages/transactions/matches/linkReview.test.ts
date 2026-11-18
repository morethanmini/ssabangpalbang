import { describe, expect, it } from 'vitest';

import type { AdminApartmentDetail } from '@/api/apartments';
import type { TransactionLinkItem } from '@/api/transactionLinks';
import {
  HANYANG_APARTMENT_KEYS,
  HANYANG_SOURCE_KEYS,
} from '@/pages/transactions/unmatched/testFixtures';

import {
  buildLinkDetailUrl,
  canSaveReview,
  compareRowsForCandidate,
  compareRowsForCurrent,
  findLink,
  formatActor,
  linkKey,
  listAddressTexts,
  otherCandidateIds,
  parseLinkDetailParams,
  pickSourceFields,
  reviewActions,
  reviewNoteError,
  sourceSampleState,
  toLinkReviewRequest,
} from './linkReview';

function link(overrides: Partial<TransactionLinkItem> = {}): TransactionLinkItem {
  return {
    aptSeq: '11680-9001',
    aptDong: '',
    apartment: {
      id: 501,
      name: '개포자이아파트',
      address: '서울특별시 강남구 개포로109길 69',
      completionYearMonth: '2004-06',
      legalDongCode: '1168010300',
    },
    transactionCount: 20,
    matchMethods: ['NAME'],
    matcherVersions: ['match-v1'],
    sourceAvailable: true,
    sourceMissingCount: 0,
    sourceSample: {
      sourceId: 1,
      dedupKey: 'k',
      aptNm: '개포자이르네',
      umdNm: '개포동',
      legalDongCode: '1168010300',
      roadAddress: '언주로7길 6',
      jibun: '1234',
      buildYear: '2022',
    },
    warnings: ['ADDRESS_MISMATCH', 'BUILD_YEAR_GAP'],
    roadCandidateIds: [],
    reviewStatus: 'UNREVIEWED',
    reviewedBy: null,
    reviewedAt: null,
    reviewNote: null,
    activeRuleId: null,
    ...overrides,
  };
}

describe('연결 키·상세 주소', () => {
  it('상세 주소를 만들고 다시 읽는다', () => {
    const url = buildLinkDetailUrl({ aptSeq: '11680-9001', aptDong: '', apartmentId: 501 });
    expect(url).toBe('/transactions/matches/links/11680-9001?aptDong=&apartmentId=501');
    expect(parseLinkDetailParams('11680-9001', '?aptDong=&apartmentId=501')).toEqual({
      aptSeq: '11680-9001',
      aptDong: '',
      apartmentId: 501,
    });
    expect(parseLinkDetailParams('11680-9999', '?aptDong=101&apartmentId=3382')?.aptDong).toBe(
      '101',
    );
  });

  it('aptDong 이 없으면 단지 전체', () => {
    expect(parseLinkDetailParams('11680-9001', '?apartmentId=501')?.aptDong).toBe('');
  });

  it.each([
    ['11680-9001', '?apartmentId=abc'],
    ['11680-9001', '?apartmentId=0'],
    ['11680-9001', '?apartmentId=-3'],
    ['11680-9001', ''],
    ['123456789012345678901', '?apartmentId=501'],
    [undefined, '?apartmentId=501'],
    ['11680-9001', `?apartmentId=501&aptDong=${'1'.repeat(31)}`],
  ])('잘못된 값(%s, %s)은 null(API 없이 404)', (aptSeq, search) => {
    expect(parseLinkDetailParams(aptSeq, search)).toBeNull();
  });

  it('연결 찾기', () => {
    const items = [link(), link({ aptDong: '101' })];
    expect(linkKey(items[1])).toBe('11680-9001|101|501');
    expect(findLink(items, { aptSeq: '11680-9001', aptDong: '101', apartmentId: 501 })).toBe(
      items[1],
    );
    expect(findLink(items, { aptSeq: '11680-9001', aptDong: '', apartmentId: 999 })).toBeNull();
  });
});

describe('검수 저장', () => {
  it('보류는 메모 필수, 완료·취소는 선택', () => {
    expect(canSaveReview('ON_HOLD', '')).toBe(false);
    expect(canSaveReview('ON_HOLD', '   ')).toBe(false);
    expect(reviewNoteError('ON_HOLD', '')).toBe('보류 사유를 입력해 주세요');
    expect(canSaveReview('ON_HOLD', '주소 확인 중')).toBe(true);
    expect(canSaveReview('CONFIRMED', '')).toBe(true);
    expect(canSaveReview('UNREVIEWED', undefined)).toBe(true);
    expect(canSaveReview(null, '메모')).toBe(false);
  });

  it('메모 500자 초과는 저장 불가', () => {
    expect(canSaveReview('CONFIRMED', 'a'.repeat(500))).toBe(true);
    expect(canSaveReview('CONFIRMED', 'a'.repeat(501))).toBe(false);
  });

  it('요청 본문: 메모 trim, 비면 키 생략', () => {
    expect(toLinkReviewRequest(link(), 'ON_HOLD', '  주소 확인 중 ')).toEqual({
      aptSeq: '11680-9001',
      aptDong: '',
      apartmentId: 501,
      status: 'ON_HOLD',
      note: '주소 확인 중',
    });
    const confirmed = toLinkReviewRequest(link(), 'CONFIRMED', '  ');
    expect(confirmed).toEqual({
      aptSeq: '11680-9001',
      aptDong: '',
      apartmentId: 501,
      status: 'CONFIRMED',
    });
    expect('note' in confirmed).toBe(false);
  });

  it('저장 선택지: 미검수면 취소 없음, STALE 은 완료·보류·취소', () => {
    expect(reviewActions('UNREVIEWED')).toEqual(['CONFIRMED', 'ON_HOLD']);
    expect(reviewActions('STALE')).toEqual(['CONFIRMED', 'ON_HOLD', 'UNREVIEWED']);
    expect(reviewActions('CONFIRMED')).toContain('UNREVIEWED');
  });

  it('관리자 표시', () => {
    expect(formatActor('ADMIN:9')).toBe('관리자 #9');
    expect(formatActor('SYSTEM')).toBe('SYSTEM');
    expect(formatActor(null)).toBe('—');
  });
});

describe('원문 표본·비교 행', () => {
  it('원문 표본 상태 3가지', () => {
    expect(sourceSampleState(link())).toBe('present');
    expect(sourceSampleState(link({ sourceSample: null, sourceMissingCount: 20 }))).toBe('missing');
    expect(sourceSampleState(link({ sourceSample: null, sourceMissingCount: 0 }))).toBe(
      'unreadable',
    );
  });

  it('현재 연결 비교: 배경 강조는 연도 행만(BUILD_YEAR_GAP), ADDRESS_MISMATCH 여도 키 행은 강조 없음', () => {
    const rows = compareRowsForCurrent(link());
    expect(rows.map((row) => [row.label, row.differs])).toEqual([
      ['단지명', false],
      ['도로명 주소', false],
      ['지번', false],
      ['법정동', false],
      ['준공연도', true],
    ]);
    // matchKeys 가 없으면(옛 응답) 색 없이 원래 값
    expect(rows.some((row) => row.keyTone !== undefined)).toBe(false);
    expect(rows[1]).toMatchObject({
      left: '언주로7길 6',
      right: '서울특별시 강남구 개포로109길 69',
    });
    expect(rows[0]).toMatchObject({ left: '개포자이르네', right: '개포자이아파트' });
    expect(rows[2]).toMatchObject({ left: '1234', right: '—' });
    expect(rows[4]).toMatchObject({ left: '2022', right: '2004' });
  });

  it('227 이름 일치(11680-380 ↔ #159): 도로명 빨강, 법정동·단지명 초록, 키 행 배경 강조 없음', () => {
    const hanyang = link({
      apartment: {
        id: 159,
        name: '압구정한양3단지',
        address: '서울특별시 강남구 압구정로 401',
        completionYearMonth: '1978-12',
        legalDongCode: '1168011000',
      },
      sourceSample: {
        sourceId: 1,
        dedupKey: 'k',
        aptNm: '한양3',
        umdNm: '압구정동',
        legalDongCode: '1168011000',
        roadAddress: '압구정로 321',
        jibun: null,
        buildYear: null,
        matchKeys: HANYANG_SOURCE_KEYS,
      },
      warnings: ['ADDRESS_MISMATCH'],
    });
    const current = {
      id: 159,
      name: '압구정한양3단지',
      matchKeys: HANYANG_APARTMENT_KEYS,
      kaptAliases: [],
    } as unknown as AdminApartmentDetail;
    const rows = compareRowsForCurrent(hanyang, current);
    expect(rows.map((row) => [row.label, row.keyTone ?? null, row.differs])).toEqual([
      ['단지명', 'same', false],
      ['도로명 주소', 'different', false],
      ['지번', null, false],
      ['법정동', 'same', false],
      ['준공연도', null, false],
    ]);
    expect(rows[1]).toMatchObject({
      left: '강남구 압구정로 321',
      right: '강남구 압구정로 401',
      leftTooltip: '원래 값: 압구정로 00321-00000',
      rightTooltip: '원래 값: 서울특별시 강남구 압구정로 401',
    });
    // 현재 아파트 상세가 없으면(실패) 색 없이 link.apartment 값
    const fallback = compareRowsForCurrent(hanyang);
    expect(fallback[1]).toEqual({
      label: '도로명 주소',
      left: '압구정로 321',
      right: '서울특별시 강남구 압구정로 401',
      differs: false,
    });
  });

  it('경고가 없으면 화면이 차이를 계산하지 않는다(값이 달라도 강조 없음)', () => {
    const rows = compareRowsForCurrent(link({ warnings: [] }));
    expect(rows.every((row) => !row.differs)).toBe(true);
  });

  it('연도 경고만 있으면 연도 행만 강조', () => {
    const rows = compareRowsForCurrent(link({ warnings: ['BUILD_YEAR_GAP'] }));
    expect(rows.filter((row) => row.differs).map((row) => row.label)).toEqual(['준공연도']);
  });

  it('원문 없음·읽지 못함은 원문 칸에 그 사실을 쓴다', () => {
    const missing = compareRowsForCurrent(
      link({ sourceSample: null, sourceMissingCount: 20, warnings: [] }),
    );
    expect(missing[0].left).toBe('원문 없음(원문 보관 전 저장분)');
    const unreadable = compareRowsForCurrent(
      link({ sourceSample: null, sourceMissingCount: 0, warnings: [] }),
    );
    expect(unreadable[0].left).toBe('원문 표본을 읽지 못했어요');
  });

  it('후보 비교는 강조 없이 이름·단지코드·주소·준공연도·세대수를 나란히', () => {
    const detail = {
      id: 2202,
      complexCode: 'A13579',
      name: '개포주공7단지',
      address: '서울특별시 강남구 개포로 310',
      dongName: '개포동',
      legalDongCode: '1168010300',
      completionYearMonth: '1983-12',
      householdCount: 900,
      source: 'KAPT',
    } as AdminApartmentDetail;
    const rows = compareRowsForCandidate(
      link({ warnings: ['MULTIPLE_ROAD_CANDIDATES'], roadCandidateIds: [2201, 2202] }),
      detail,
    );
    expect(rows.every((row) => !row.differs)).toBe(true);
    expect(rows.map((row) => row.label)).toEqual([
      '단지명',
      '단지코드',
      '도로명 주소',
      '지번',
      '법정동',
      '준공연도',
      '세대수',
    ]);
    expect(rows[1].right).toBe('A13579');
    expect(rows[5].right).toBe('1983');
    expect(rows[6].right).toBe('900');
    expect(rows.some((row) => row.keyTone !== undefined)).toBe(false);
  });

  it('후보 비교도 matchKeys 가 양쪽에 있으면 키 3행에 색', () => {
    const detail = {
      id: 2202,
      complexCode: 'A13579',
      name: '압구정한양3단지',
      address: '서울특별시 강남구 압구정로 401',
      dongName: '압구정동',
      legalDongCode: '1168011000',
      completionYearMonth: null,
      householdCount: null,
      matchKeys: HANYANG_APARTMENT_KEYS,
      kaptAliases: [],
    } as unknown as AdminApartmentDetail;
    const withKeys = link({
      sourceSample: { ...link().sourceSample!, matchKeys: HANYANG_SOURCE_KEYS },
    });
    const rows = compareRowsForCandidate(withKeys, detail);
    expect(rows.filter((row) => row.keyTone).map((row) => [row.label, row.keyTone])).toEqual([
      ['단지명', 'same'],
      ['도로명 주소', 'different'],
      ['법정동', 'same'],
    ]);
    expect(rows.every((row) => !row.differs)).toBe(true);
  });

  it('현재 연결이 아닌 후보만', () => {
    expect(
      otherCandidateIds(
        link({
          apartment: { ...link().apartment, id: 2201 },
          roadCandidateIds: [2201, 2202, 2202],
        }),
      ),
    ).toEqual([2202]);
  });
});

describe('listAddressTexts: 227 목록 도로명 주소 열', () => {
  const withKeys = (
    sourceKeys: typeof HANYANG_SOURCE_KEYS | undefined,
    apartmentKeys: typeof HANYANG_APARTMENT_KEYS | undefined,
  ) => {
    const base = link();
    return link({
      sourceSample: base.sourceSample && { ...base.sourceSample, matchKeys: sourceKeys },
      apartment: { ...base.apartment, matchKeys: apartmentKeys },
    });
  };

  it('도로명 key 가 다르면 두 칸 모두 정제 표시값·빨강, 툴팁은 원래 값', () => {
    expect(listAddressTexts(withKeys(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS))).toEqual({
      source: {
        text: '강남구 압구정로 321',
        tone: 'different',
        tooltip: '원래 값: 압구정로 00321-00000',
      },
      apartment: {
        text: '강남구 압구정로 401',
        tone: 'different',
        tooltip: '원래 값: 서울특별시 강남구 압구정로 401',
      },
    });
  });

  it('도로명 key 가 같으면 초록', () => {
    const result = listAddressTexts(withKeys(HANYANG_SOURCE_KEYS, HANYANG_SOURCE_KEYS));
    expect(result.source?.tone).toBe('same');
    expect(result.apartment).toMatchObject({ tone: 'same', text: '강남구 압구정로 321' });
  });

  it('아파트 matchKeys 가 없으면(옛 백엔드) 원래 값만, 색 없음', () => {
    expect(listAddressTexts(withKeys(HANYANG_SOURCE_KEYS, undefined))).toEqual({
      source: { text: '언주로7길 6' },
      apartment: { text: '서울특별시 강남구 개포로109길 69' },
    });
    expect(listAddressTexts(withKeys(undefined, HANYANG_APARTMENT_KEYS)).apartment).toEqual({
      text: '서울특별시 강남구 개포로109길 69',
    });
  });

  it('원문 표본이 없으면 source null, 아파트는 원래 값', () => {
    const result = listAddressTexts(
      link({
        sourceSample: null,
        apartment: { ...link().apartment, address: null, matchKeys: HANYANG_APARTMENT_KEYS },
      }),
    );
    expect(result).toEqual({ source: null, apartment: { text: '—' } });
  });
});

describe('pickSourceFields', () => {
  it('문자열 키만 읽고 도로명+본번(앞 0 제거)', () => {
    expect(
      pickSourceFields({
        aptNm: '개포자이르네',
        roadNm: '언주로7길',
        roadNmBonbun: '00006',
        roadNmBubun: '00000',
        jibun: '1234',
        buildYear: '2022',
        umdNm: '개포동',
        dealAmount: '100,000',
      }),
    ).toEqual({
      aptNm: '개포자이르네',
      road: '언주로7길 6',
      jibun: '1234',
      buildYear: '2022',
      umdNm: '개포동',
    });
  });

  it('부번이 있으면 본번-부번', () => {
    expect(
      pickSourceFields({ roadNm: '개포로', roadNmBonbun: '0310', roadNmBubun: '0002' }).road,
    ).toBe('개포로 310-2');
  });

  it('키가 없거나 문자열이 아니면 "—"', () => {
    expect(pickSourceFields({ aptNm: 3, buildYear: null, jibun: { x: 1 } })).toEqual({
      aptNm: '—',
      road: '—',
      jibun: '—',
      buildYear: '—',
      umdNm: '—',
    });
    expect(pickSourceFields(null).aptNm).toBe('—');
  });
});
