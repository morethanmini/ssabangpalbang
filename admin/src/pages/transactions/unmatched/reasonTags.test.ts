import { describe, expect, it } from 'vitest';

import { reasonTags } from './reasonTags';
import { SANGJI_SOURCE_KEYS, makeGroup, makeKeySet, makeMatchKeyCompare } from './testFixtures';

const NO_ROAD_SOURCE_KEYS = makeKeySet(
  [null, null, null],
  ['1168010100', '역삼동', '역삼동 (1168010100)'],
  ['상지리츠빌', '상지리츠빌', '상지리츠빌'],
);

function verdict(reasonCode: string) {
  return {
    matched: false,
    matchMethod: null,
    apartmentId: null,
    reasonCode,
    candidateApartmentIds: [],
  };
}

function labels(patch: Parameters<typeof makeGroup>[0]) {
  return reasonTags(makeGroup(patch)).map((tag) => tag.label);
}

describe('사유 태그', () => {
  it('부분일치 보류는 도로명 불일치 + 단지명 부분일치', () => {
    expect(
      labels({
        countsByReason: { REVIEW_REQUIRED: 2 },
        matchKeyCompare: makeMatchKeyCompare({ verdict: verdict('REVIEW_REQUIRED') }),
      }),
    ).toEqual(['도로명 불일치', '단지명 부분일치']);
  });

  it('원문에 도로명이 없으면 도로명 없음', () => {
    expect(
      labels({
        countsByReason: { REVIEW_REQUIRED: 1 },
        matchKeyCompare: makeMatchKeyCompare({ source: NO_ROAD_SOURCE_KEYS }),
      }),
    ).toEqual(['도로명 없음', '단지명 부분일치']);
  });

  it('같은 도로명 아파트가 2개 이상이면 도로명 복수 일치', () => {
    expect(
      labels({
        countsByReason: { AMBIGUOUS_MATCH: 1 },
        matchKeyCompare: makeMatchKeyCompare({
          sameRoadApartmentIds: [3382, 3383],
          verdict: verdict('AMBIGUOUS_MATCH'),
        }),
      }),
    ).toEqual(['도로명 복수 일치']);
  });

  it('도로명 0이고 단지명이 여럿이면 도로명 불일치 + 단지명 복수 일치', () => {
    expect(
      labels({
        countsByReason: { AMBIGUOUS_MATCH: 1 },
        matchKeyCompare: makeMatchKeyCompare({
          sameNameApartmentIds: [3382, 3383],
          verdict: verdict('AMBIGUOUS_MATCH'),
        }),
      }),
    ).toEqual(['도로명 불일치', '단지명 복수 일치']);
  });

  it('지금 판정이 저장 사유와 다르면 단계를 가르지 않는다', () => {
    expect(
      labels({
        countsByReason: { AMBIGUOUS_MATCH: 1 },
        matchKeyCompare: makeMatchKeyCompare({ sameRoadApartmentIds: [3382, 3383] }),
      }),
    ).toEqual(['후보 복수 일치']);
    expect(labels({ countsByReason: { AMBIGUOUS_MATCH: 1 }, matchKeyCompare: null })).toEqual([
      '후보 복수 일치',
    ]);
  });

  it('모든 단계에서 못 찾으면 일치 단지 없음 하나', () => {
    expect(
      labels({
        countsByReason: { APARTMENT_NOT_FOUND: 3 },
        matchKeyCompare: makeMatchKeyCompare(),
      }),
    ).toEqual(['일치 단지 없음']);
  });

  it('같은 값 아파트가 있는데 못 찾음이면 지운 수동 규칙에 막힌 것', () => {
    expect(
      labels({
        countsByReason: { APARTMENT_NOT_FOUND: 3 },
        matchKeyCompare: makeMatchKeyCompare({ sameRoadApartmentIds: [4001] }),
      }),
    ).toEqual(['연결 해제한 단지']);
  });

  it('등록 등으로 지금은 매칭되면 저장 사유 기준 태그', () => {
    expect(
      labels({
        countsByReason: { APARTMENT_NOT_FOUND: 3 },
        matchKeyCompare: makeMatchKeyCompare({
          source: SANGJI_SOURCE_KEYS,
          sameRoadApartmentIds: [4001],
          verdict: { ...verdict('APARTMENT_NOT_FOUND'), matched: true, reasonCode: null },
        }),
      }),
    ).toEqual(['일치 단지 없음']);
  });

  it('원문 오류 사유', () => {
    expect(labels({ countsByReason: { INVALID_FIELD: 1, PARSE_ERROR: 2 } })).toEqual([
      '원문 숫자 오류',
      '원문 형식 오류',
    ]);
  });

  it('사유가 섞이면 많은 순으로 합치고 같은 태그는 한 번만', () => {
    expect(
      labels({
        countsByReason: { APARTMENT_NOT_FOUND: 11, REVIEW_REQUIRED: 1 },
        matchKeyCompare: makeMatchKeyCompare(),
      }),
    ).toEqual(['일치 단지 없음', '도로명 불일치', '단지명 부분일치']);
  });
});
