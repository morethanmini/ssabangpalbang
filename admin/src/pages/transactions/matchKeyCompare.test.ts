import { describe, expect, it } from 'vitest';

import type { KaptAlias } from '@/api/apartments';
import type { TransactionLinkSourceSample } from '@/api/transactionLinks';

import {
  MATCH_KEY_COPY,
  MATCH_KEY_FIXED_COPY,
  candidateResultLine,
  compareKey,
  compareKeys,
  keyRow,
  linkResultLines,
  rawKeyRow,
  sourceKeyCells,
  sourceVariantNote,
  verdictLine,
} from './matchKeyCompare';
import { FORBIDDEN_PATTERNS as REVIEW_FORBIDDEN } from './matches/copy';
import { FORBIDDEN_PATTERNS as UNMATCHED_FORBIDDEN } from './unmatched/copy';
import {
  HANYANG_APARTMENT_KEYS,
  HANYANG_SOURCE_KEYS,
  SANGJI_SOURCE_KEYS,
  makeKeySet,
  makeMatchKeyCompare,
} from './unmatched/testFixtures';

const sample = (
  matchKeys: TransactionLinkSourceSample['matchKeys'] = HANYANG_SOURCE_KEYS,
): TransactionLinkSourceSample => ({
  sourceId: 1,
  dedupKey: 'k',
  aptNm: '한양3',
  umdNm: '압구정동',
  legalDongCode: '1168011000',
  roadAddress: '압구정로 321',
  jibun: null,
  buildYear: null,
  matchKeys,
});

/** 세 칸 모두 원문과 다른 아파트 */
const OTHER_KEYS = makeKeySet(
  ['11680|논현로|10|0', '강남구 논현로 10', '서울특별시 강남구 논현로 10'],
  ['1168010800', '논현동', '논현동 (1168010800)'],
  ['논현', '논현', '논현아파트'],
);

describe('compareKey: 키 문자열만 비교', () => {
  it('227 이름 일치(11680-380 ↔ #159): 도로명 빨강, 법정동·단지명 초록', () => {
    const road = compareKey(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS, [], 'roadAddress');
    expect(road).toEqual({
      tone: 'different',
      leftText: '강남구 압구정로 321',
      rightText: '강남구 압구정로 401',
      leftTooltip: '원래 값: 압구정로 00321-00000',
      rightTooltip: '원래 값: 서울특별시 강남구 압구정로 401',
    });
    expect(compareKey(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS, [], 'legalDong')).toMatchObject({
      tone: 'same',
      leftText: '압구정동',
      rightText: '압구정동',
    });
    expect(compareKey(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS, [], 'name')).toMatchObject({
      tone: 'same',
      leftText: '한양3',
      rightText: '한양3',
      rightTooltip: '원래 값: 압구정한양3단지',
    });
  });

  it('어느 쪽이든 MatchKeySet 이 없으면 비교 불가(null)', () => {
    expect(compareKey(undefined, HANYANG_APARTMENT_KEYS, [], 'name')).toBeNull();
    expect(compareKey(HANYANG_SOURCE_KEYS, null, [], 'name')).toBeNull();
    expect(compareKeys(HANYANG_SOURCE_KEYS, undefined)).toBeNull();
  });

  it('원래 값(raw)이 같아도 키가 다르면 빨강, 원래 값이 달라도 키가 같으면 초록', () => {
    const left = makeKeySet([null, null, null], ['A', '대치동', '대치동 (A)'], ['x', 'x', '같음']);
    const right = makeKeySet([null, null, null], ['B', '대치동', '대치동 (B)'], ['x', 'x', '다름']);
    expect(compareKey(left, right, [], 'legalDong')?.tone).toBe('different');
    expect(compareKey(left, right, [], 'name')?.tone).toBe('same');
  });

  it('원문 key 가 null 이면 아파트 key 도 null 이어도 빨강(같다고 보지 않음)', () => {
    const left = makeKeySet([null, null, '압구정로'], ['1', '1', '1'], ['a', 'a', 'a']);
    const right = makeKeySet(
      [null, null, '서울특별시 강남구 대치동 316'],
      ['1', '1', '1'],
      ['a', 'a', 'a'],
    );
    expect(compareKey(left, right, [], 'roadAddress')).toEqual({
      tone: 'different',
      leftText: '압구정로',
      rightText: '서울특별시 강남구 대치동 316',
      leftTooltip: '원래 값: 압구정로\n정제 값을 만들 수 없어 비교하지 못해요',
      rightTooltip: '원래 값: 서울특별시 강남구 대치동 316\n정제 값을 만들 수 없어 비교하지 못해요',
    });
  });

  it('아파트 주소가 도로명 형식이 아니면 raw 를 빨강, 툴팁에 비교 불가 안내', () => {
    const apartment = makeKeySet(
      [null, null, '서울특별시 강남구 대치동 316'],
      ['1168011000', '압구정동', null],
      ['한양3', '한양3', null],
    );
    const road = compareKey(HANYANG_SOURCE_KEYS, apartment, [], 'roadAddress');
    expect(road?.tone).toBe('different');
    expect(road?.rightText).toBe('서울특별시 강남구 대치동 316');
    expect(road?.rightTooltip).toBe(
      '원래 값: 서울특별시 강남구 대치동 316\n정제 값을 만들 수 없어 비교하지 못해요',
    );
    expect(compareKey(HANYANG_SOURCE_KEYS, apartment, [], 'name')?.rightTooltip).toBe(
      '원래 값 없음',
    );
  });

  it('display·raw 가 모두 없으면 "—"', () => {
    const empty = makeKeySet([null, null, null], [null, null, null], [null, null, null]);
    expect(compareKey(empty, empty, [], 'name')).toMatchObject({
      tone: 'different',
      leftText: '—',
      leftTooltip: '원래 값 없음\n정제 값을 만들 수 없어 비교하지 못해요',
    });
  });

  it('흡수 별칭(ABSORBED)의 키가 원문과 같으면 초록, 아파트 칸은 별칭 값과 안내', () => {
    const aliasKeys = makeKeySet(
      ['11680|압구정로|321|0', '강남구 압구정로 321', '서울특별시 강남구 압구정로 321'],
      ['1168011000', '압구정동', '압구정동 (1168011000)'],
      ['한양3', '한양3', '한양3차'],
    );
    const aliases: KaptAlias[] = [
      { kaptCode: 'A1', role: 'PRIMARY', name: 'p', address: null, matchKeys: null },
      { kaptCode: 'A13581102', role: 'ABSORBED', name: 'a', address: null, matchKeys: aliasKeys },
    ];
    expect(compareKey(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS, aliases, 'roadAddress')).toEqual(
      {
        tone: 'same',
        leftText: '강남구 압구정로 321',
        rightText: '강남구 압구정로 321',
        leftTooltip: '원래 값: 압구정로 00321-00000',
        rightTooltip:
          '원래 값: 서울특별시 강남구 압구정로 321\n병합으로 흡수한 단지코드 A13581102의 값과 같아요',
      },
    );
  });

  it('PRIMARY 별칭·키 없는 별칭은 보지 않는다', () => {
    const aliases: KaptAlias[] = [
      { kaptCode: 'A1', role: 'PRIMARY', name: 'p', address: null, matchKeys: HANYANG_SOURCE_KEYS },
      { kaptCode: 'A2', role: 'ABSORBED', name: 'a', address: null },
    ];
    expect(
      compareKey(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS, aliases, 'roadAddress')?.tone,
    ).toBe('different');
  });
});

describe('흡수 별칭: 법정동·단지명은 같은 행 조합으로 판정(계약 검토 m1)', () => {
  // 원문 (L=압구정동, N=한양3)
  const absorbedAlias = (kaptCode: string, keys: KaptAlias['matchKeys']): KaptAlias => ({
    kaptCode,
    role: 'ABSORBED',
    name: 'a',
    address: null,
    matchKeys: keys,
  });
  /** 아파트 행 (L, M): 법정동만 같음 */
  const apartmentLM = makeKeySet(
    ['11680|압구정로|401|0', '강남구 압구정로 401', '서울특별시 강남구 압구정로 401'],
    ['1168011000', '압구정동', '압구정동 (1168011000)'],
    ['현대', '현대', '압구정현대'],
  );
  /** 별칭 (L2, N): 단지명만 같음 */
  const aliasL2N = makeKeySet(
    ['11680|논현로|10|0', '강남구 논현로 10', '서울특별시 강남구 논현로 10'],
    ['1168010800', '논현동', '논현동 (1168010800)'],
    ['한양3', '한양3', '한양3차'],
  );
  /** 별칭 (L, N): 두 칸 모두 같음 */
  const aliasLN = makeKeySet(
    [null, null, '서울특별시 강남구 압구정동 1'],
    ['1168011000', '압구정동', '압구정동 (1168011000)'],
    ['한양3', '한양3', '압구정한양3차'],
  );

  it('아파트 행 (L, M) + 별칭 (L2, N), 원문 (L, N)이면 행을 섞지 않아 단지명 빨강 → 법정동·단지명 불일치', () => {
    const aliases = [absorbedAlias('A1', aliasL2N)];
    const keys = compareKeys(HANYANG_SOURCE_KEYS, apartmentLM, aliases);
    expect(keys?.legalDong).toMatchObject({ tone: 'same', rightText: '압구정동' });
    expect(keys?.name).toEqual({
      tone: 'different',
      leftText: '한양3',
      rightText: '현대',
      leftTooltip: '원래 값: 한양3',
      rightTooltip: '원래 값: 압구정현대',
    });
    expect(candidateResultLine(HANYANG_SOURCE_KEYS, apartmentLM, aliases)).toBe(
      '도로명 주소도, 법정동·단지명도 달라요',
    );
  });

  it('한 별칭이 법정동·단지명 모두 같으면 두 칸 모두 그 별칭 값과 안내로 초록', () => {
    const aliases = [absorbedAlias('A1', aliasL2N), absorbedAlias('A2', aliasLN)];
    const keys = compareKeys(HANYANG_SOURCE_KEYS, apartmentLM, aliases);
    expect(keys?.legalDong).toEqual({
      tone: 'same',
      leftText: '압구정동',
      rightText: '압구정동',
      leftTooltip: '원래 값: 압구정동 (1168011000)',
      rightTooltip: '원래 값: 압구정동 (1168011000)\n병합으로 흡수한 단지코드 A2의 값과 같아요',
    });
    expect(keys?.name).toEqual({
      tone: 'same',
      leftText: '한양3',
      rightText: '한양3',
      leftTooltip: '원래 값: 한양3',
      rightTooltip: '원래 값: 압구정한양3차\n병합으로 흡수한 단지코드 A2의 값과 같아요',
    });
    expect(candidateResultLine(HANYANG_SOURCE_KEYS, apartmentLM, aliases)).toBe(
      '법정동·단지명이 같아요',
    );
  });

  it('아파트 행이 두 칸 모두 같으면 별칭이 있어도 아파트 행 값(안내 없음)', () => {
    const keys = compareKeys(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS, [
      absorbedAlias('A2', aliasLN),
    ]);
    expect(keys?.name.rightTooltip).toBe('원래 값: 압구정한양3단지');
    expect(keys?.legalDong.rightTooltip).toBe('원래 값: 압구정동 (1168011000)');
  });

  it('원문 법정동 key 가 null 이면 별칭 조합으로도 같다고 보지 않는다(단지명은 아파트 행과 칸별 비교)', () => {
    const source = makeKeySet(
      ['11680|압구정로|321|0', '강남구 압구정로 321', '압구정로 00321-00000'],
      [null, null, '압구정동 (116801100)'],
      ['한양3', '한양3', '한양3'],
    );
    const keys = compareKeys(source, apartmentLM, [absorbedAlias('A2', aliasLN)]);
    expect(keys?.legalDong.tone).toBe('different');
    expect(keys?.name).toMatchObject({ tone: 'different', rightText: '현대' });
  });

  it('도로명 주소는 칸 독립: 법정동·단지명이 다른 별칭이라도 도로명 key 가 같으면 초록', () => {
    const aliasRoad = makeKeySet(
      ['11680|압구정로|321|0', '강남구 압구정로 321', '서울특별시 강남구 압구정로 321'],
      ['1168010800', '논현동', '논현동 (1168010800)'],
      ['다름', '다름', '다름'],
    );
    const keys = compareKeys(HANYANG_SOURCE_KEYS, apartmentLM, [absorbedAlias('A3', aliasRoad)]);
    expect(keys?.roadAddress).toMatchObject({
      tone: 'same',
      rightText: '강남구 압구정로 321',
      rightTooltip:
        '원래 값: 서울특별시 강남구 압구정로 321\n병합으로 흡수한 단지코드 A3의 값과 같아요',
    });
    expect(keys?.name.tone).toBe('different');
  });
});

describe('keyRow', () => {
  it('비교되면 정제 값·톤·툴팁, 배경 강조 없음', () => {
    const keys = compareKeys(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS);
    expect(keyRow('roadAddress', keys?.roadAddress, { left: 'a', right: 'b' })).toEqual({
      label: '도로명 주소',
      left: '강남구 압구정로 321',
      right: '강남구 압구정로 401',
      differs: false,
      keyTone: 'different',
      leftTooltip: '원래 값: 압구정로 00321-00000',
      rightTooltip: '원래 값: 서울특별시 강남구 압구정로 401',
    });
  });

  it('비교 불가면 fallback 글자만(색·툴팁 없음)', () => {
    expect(keyRow('legalDong', null, { left: 'a', right: 'b' })).toEqual({
      label: '법정동',
      left: 'a',
      right: 'b',
      differs: false,
    });
  });
});

describe('rawKeyRow: 원래 값 글자 + 정제 값 비교 색(225 추천 표)', () => {
  it('글자는 fallback(원래 값), 색은 정제 값 비교, 툴팁은 비교한 정제 값', () => {
    const keys = compareKeys(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS);
    expect(rawKeyRow('name', keys?.name, { left: '한양3차', right: '압구정한양3단지' })).toEqual({
      label: '단지명',
      left: '한양3차',
      right: '압구정한양3단지',
      differs: false,
      keyTone: 'same',
      leftTooltip: '비교한 정제 값: 한양3',
      rightTooltip: '비교한 정제 값: 한양3',
    });
  });

  it('키가 없어 비교 불가 안내가 있으면 정제 값 줄을 넣지 않는다', () => {
    const left = makeKeySet([null, null, '압구정로'], ['1', '1', '1'], ['a', 'a', 'a']);
    const keys = compareKeys(left, left);
    expect(rawKeyRow('roadAddress', keys?.roadAddress, { left: 'a', right: 'b' })).toMatchObject({
      keyTone: 'different',
      leftTooltip: '정제 값을 만들 수 없어 비교하지 못해요',
    });
  });

  it('흡수 별칭 안내는 그대로 남긴다', () => {
    const aliasRoad = makeKeySet(
      ['11680|압구정로|321|0', '강남구 압구정로 321', '서울특별시 강남구 압구정로 321'],
      ['1168010800', '논현동', '논현동 (1168010800)'],
      ['다름', '다름', '다름'],
    );
    const aliases: KaptAlias[] = [
      { kaptCode: 'A3', role: 'ABSORBED', name: 'a', address: null, matchKeys: aliasRoad },
    ];
    const keys = compareKeys(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS, aliases);
    expect(
      rawKeyRow('roadAddress', keys?.roadAddress, { left: 'a', right: 'b' }).rightTooltip,
    ).toBe('비교한 정제 값: 강남구 압구정로 321\n병합으로 흡수한 단지코드 A3의 값과 같아요');
  });

  it('비교 불가면 keyRow 와 같다', () => {
    expect(rawKeyRow('legalDong', null, { left: 'a', right: 'b' })).toEqual(
      keyRow('legalDong', null, { left: 'a', right: 'b' }),
    );
  });
});

describe('linkResultLines: 227 결과 줄', () => {
  const link = (patch: Partial<Parameters<typeof linkResultLines>[0]> = {}) => ({
    matchMethods: ['NAME'],
    activeRuleId: null,
    sourceSample: sample(),
    ...patch,
  });

  it('이름 일치 + 도로명 다름', () => {
    expect(linkResultLines(link(), HANYANG_APARTMENT_KEYS)).toEqual([
      '도로명 주소는 다르지만 법정동·단지명이 같아서 연결',
    ]);
  });

  it('이름 일치 + 셋 다 같음 / 비교 불가', () => {
    expect(linkResultLines(link(), HANYANG_SOURCE_KEYS)).toEqual(['법정동·단지명이 같아서 연결']);
    expect(linkResultLines(link(), undefined)).toEqual(['법정동·단지명이 같아서 연결']);
  });

  it('이름 일치인데 지금 법정동·단지명 중 하나가 다름', () => {
    expect(linkResultLines(link(), OTHER_KEYS)).toEqual([
      '법정동·단지명이 같아서 연결됐지만 지금 값은 달라요',
    ]);
  });

  it('도로명 일치: 같음·비교 불가 / 지금 다름', () => {
    const road = link({ matchMethods: ['ROAD_ADDRESS'] });
    expect(linkResultLines(road, HANYANG_SOURCE_KEYS)).toEqual(['도로명 주소가 같아서 연결']);
    expect(linkResultLines(road, null)).toEqual(['도로명 주소가 같아서 연결']);
    expect(linkResultLines(road, HANYANG_APARTMENT_KEYS)).toEqual([
      '도로명 주소가 같아서 연결됐지만 지금 값은 달라요',
    ]);
  });

  it('수동 규칙: 규칙 id 있음·없음(세 키가 달라도 규칙 문구)', () => {
    expect(
      linkResultLines(link({ matchMethods: ['MANUAL_RULE'], activeRuleId: 12 }), OTHER_KEYS),
    ).toEqual(['수동 규칙 #12로 연결 — 기준 값이 달라도 규칙이 우선해요']);
    expect(linkResultLines(link({ matchMethods: ['MANUAL_RULE'] }), OTHER_KEYS)).toEqual([
      '수동 규칙으로 연결됐지만 지금 살아 있는 규칙이 없어요',
    ]);
    const rows = compareKeys(HANYANG_SOURCE_KEYS, OTHER_KEYS);
    expect([rows?.name.tone, rows?.roadAddress.tone, rows?.legalDong.tone]).toEqual([
      'different',
      'different',
      'different',
    ]);
  });

  it('여러 방식은 MATCH_METHODS 순서, 모르는 값은 뒤에 코드 그대로', () => {
    expect(
      linkResultLines(
        link({ matchMethods: ['X_NEW', 'NAME_PARTIAL', 'NAME', 'ROAD_ADDRESS'] }),
        HANYANG_SOURCE_KEYS,
      ),
    ).toEqual([
      '도로명 주소가 같아서 연결',
      '법정동·단지명이 같아서 연결',
      '단지명 일부가 같아서 연결(옛 부분일치)',
      '매칭 방식 X_NEW로 연결',
    ]);
  });

  it('원문 없음·원문 matchKeys 없음(옛 백엔드)이면 줄 없음', () => {
    expect(linkResultLines(link({ sourceSample: null }), HANYANG_APARTMENT_KEYS)).toEqual([]);
    const oldSample = { ...sample(), matchKeys: undefined };
    expect(linkResultLines(link({ sourceSample: oldSample }), HANYANG_APARTMENT_KEYS)).toEqual([]);
  });
});

describe('candidateResultLine: 후보 카드 결과 줄', () => {
  it('네 가지 + 비교 불가', () => {
    expect(candidateResultLine(HANYANG_SOURCE_KEYS, HANYANG_SOURCE_KEYS)).toBe(
      '도로명 주소·법정동·단지명이 모두 같아요',
    );
    const roadOnly = makeKeySet(
      ['11680|압구정로|321|0', '강남구 압구정로 321', null],
      ['9', '9', null],
      ['9', '9', null],
    );
    expect(candidateResultLine(HANYANG_SOURCE_KEYS, roadOnly)).toBe('도로명 주소가 같아요');
    expect(candidateResultLine(HANYANG_SOURCE_KEYS, HANYANG_APARTMENT_KEYS)).toBe(
      '법정동·단지명이 같아요',
    );
    expect(candidateResultLine(HANYANG_SOURCE_KEYS, OTHER_KEYS)).toBe(
      '도로명 주소도, 법정동·단지명도 달라요',
    );
    expect(candidateResultLine(undefined, HANYANG_SOURCE_KEYS)).toBeNull();
    expect(candidateResultLine(HANYANG_SOURCE_KEYS, undefined)).toBeNull();
  });
});

describe('verdictLine: 225 판정 줄', () => {
  it('같은 값 아파트 없는 APARTMENT_NOT_FOUND(상지리츠빌)', () => {
    expect(verdictLine(makeMatchKeyCompare())).toBe(
      '도로명 주소가 같은 아파트도, 법정동·단지명이 같은 아파트도 없어 미매칭',
    );
  });

  it('같은 값 아파트가 있는데 NOT_FOUND = 지운 수동 규칙 차단', () => {
    expect(verdictLine(makeMatchKeyCompare({ sameNameApartmentIds: [77] }))).toBe(
      '같은 값의 아파트가 지운 수동 규칙의 아파트라 자동 연결하지 않아 미매칭',
    );
  });

  it('지금 기준 연결(도로명·법정동·단지명·수동 규칙)', () => {
    const matched = (matchMethod: string) =>
      makeMatchKeyCompare({
        sameRoadApartmentIds: [4001],
        verdict: {
          matched: true,
          matchMethod,
          apartmentId: 4001,
          reasonCode: null,
          candidateApartmentIds: [],
        },
      });
    expect(verdictLine(matched('ROAD_ADDRESS'))).toBe(
      '지금 기준으로는 도로명 주소가 같은 #4001에 연결돼요. 재처리하면 연결돼요',
    );
    expect(verdictLine(matched('NAME'))).toBe(
      '지금 기준으로는 법정동·단지명이 같은 #4001에 연결돼요. 재처리하면 연결돼요',
    );
    expect(verdictLine(matched('MANUAL_RULE'))).toBe(
      '지금 기준으로는 수동 규칙으로 #4001에 연결돼요. 재처리하면 연결돼요',
    );
  });

  it.each([
    ['AMBIGUOUS_MATCH', '같은 값의 아파트가 여러 개라 하나로 정하지 못해 미매칭'],
    ['REVIEW_REQUIRED', '단지명 일부만 같은 아파트가 있어 확인 대기'],
    ['INVALID_FIELD', '원문 시군구·법정동 코드가 잘못돼 기준 값을 만들 수 없어 미매칭'],
    ['SOMETHING_NEW', '미매칭(SOMETHING_NEW)'],
  ])('%s', (reasonCode, expected) => {
    expect(
      verdictLine(
        makeMatchKeyCompare({
          sameRoadApartmentIds: [1, 2],
          verdict: {
            matched: false,
            matchMethod: null,
            apartmentId: null,
            reasonCode,
            candidateApartmentIds: [1, 2],
          },
        }),
      ),
    ).toBe(expected);
  });

  it('null = 원문을 읽지 못함, undefined(옛 백엔드) = 줄 없음', () => {
    expect(verdictLine(null)).toBe('원문을 읽지 못해 기준 값을 비교할 수 없어요');
    expect(verdictLine(undefined)).toBeNull();
  });

  it('원문 기준 값 여러 가지 안내', () => {
    expect(sourceVariantNote(makeMatchKeyCompare({ sourceVariantCount: 2 }))).toBe(
      '원문 기준 값이 2가지예요. 가장 많은 값으로 비교했어요.',
    );
    expect(sourceVariantNote(makeMatchKeyCompare())).toBeNull();
    expect(sourceVariantNote(null)).toBeNull();
  });
});

describe('sourceKeyCells: 후보 없을 때 원문 기준 값 카드', () => {
  it('정제 값과 원래 값 툴팁', () => {
    expect(sourceKeyCells(SANGJI_SOURCE_KEYS)).toEqual({
      name: { text: '상지리츠빌', tooltip: '원래 값: 상지리츠빌' },
      roadAddress: { text: '강남구 언주로 320', tooltip: '원래 값: 언주로 00320-00000' },
      legalDong: { text: '역삼동', tooltip: '원래 값: 역삼동 (1168010100)' },
    });
  });

  it('원문 코드 오류(세 키 null)면 원래 값을 보이고 비교 불가 안내', () => {
    const invalid = makeKeySet(
      [null, null, '언주로 00320-00000'],
      [null, null, '역삼동 (116810100)'],
      [null, null, '상지리츠빌'],
    );
    expect(sourceKeyCells(invalid).roadAddress).toEqual({
      text: '언주로 00320-00000',
      tooltip: '원래 값: 언주로 00320-00000\n정제 값을 만들 수 없어 비교하지 못해요',
    });
  });
});

describe('문구 금지어', () => {
  function collect(value: unknown, out: string[] = []): string[] {
    if (typeof value === 'string') out.push(value);
    else if (typeof value === 'function') {
      const result = (value as (...args: unknown[]) => unknown)(17, 3382);
      if (typeof result === 'string') out.push(result);
    } else if (value && typeof value === 'object')
      Object.values(value).forEach((item) => collect(item, out));
    return out;
  }
  const all = collect({ MATCH_KEY_COPY, MATCH_KEY_FIXED_COPY });

  it('문구가 비어 있지 않다', () => {
    expect(all.length).toBeGreaterThan(30);
  });

  it.each([...REVIEW_FORBIDDEN, ...UNMATCHED_FORBIDDEN].map((p) => [String(p), p] as const))(
    '어떤 문구에도 %s 가 없다',
    (_, pattern) => {
      for (const text of all) expect(text).not.toMatch(pattern);
    },
  );
});
