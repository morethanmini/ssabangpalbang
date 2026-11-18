import { describe, expect, it } from 'vitest';

import type {
  KakaoAddressResult,
  KakaoPlace,
  KakaoRegionResult,
} from '@/components/apartment/kakao/kakaoTypes';

import { EMPTY_FORM_VALUES, type ApartmentFormValues } from './apartmentForm';
import {
  PLACE_OVERWRITE_FIELDS,
  addressMatchKey,
  applyPlaceFill,
  arrangePlaces,
  buildPlaceSourceNote,
  checksRegistered,
  classifyPlace,
  hintNameKey,
  isSeoulAddress,
  legalDongFromRegions,
  pickLegalDong,
  placeAddress,
  placeFillValues,
  placeSearchKeyword,
  registeredLookupFor,
  registeredLookupKeyword,
  registeredMatches,
} from './placeSearch';

const P1: KakaoPlace = {
  id: '8238425',
  place_name: '개포자이프레지던스',
  category_name: '부동산 > 주거시설 > 아파트',
  address_name: '서울 강남구 개포동 189',
  road_address_name: '서울 강남구 개포로 310',
  x: '127.0612',
  y: '37.4797',
  place_url: 'http://place.map.kakao.com/8238425',
};

const P1_GEOCODE: KakaoAddressResult[] = [
  {
    address_name: '서울 강남구 개포로 310',
    address: {
      address_name: '서울 강남구 개포동 189',
      b_code: '1168010300',
      region_1depth_name: '서울',
      region_2depth_name: '강남구',
      region_3depth_name: '개포동',
      region_3depth_h_name: '개포1동',
    },
    road_address: { address_name: '서울 강남구 개포로 310' },
  },
];

function place(overrides: Partial<KakaoPlace>): KakaoPlace {
  return { ...P1, ...overrides };
}

describe('placeFillValues / pickLegalDong', () => {
  it('P1 + 지오코딩 → 8칸(법정동 이름은 행정동이 아닌 법정동)', () => {
    expect(placeFillValues(P1, pickLegalDong(P1_GEOCODE, P1))).toEqual({
      name: '개포자이프레지던스',
      address: '서울 강남구 개포로 310',
      legalDongCode: '1168010300',
      districtName: '강남구',
      dongName: '개포동',
      latitude: 37.4797,
      longitude: 127.0612,
      sourceNote: '카카오맵: 개포자이프레지던스 (http://place.map.kakao.com/8238425)',
    });
  });

  it('법정동을 못 찾으면 코드·이름은 빈 값, 시군구는 주소에서 추정', () => {
    const fill = placeFillValues(P1, null);
    expect(fill.legalDongCode).toBe('');
    expect(fill.dongName).toBe('');
    expect(fill.districtName).toBe('강남구');
  });

  it('결과가 없거나 b_code 가 10자리가 아니면 null', () => {
    expect(pickLegalDong([], P1)).toBeNull();
    const broken: KakaoAddressResult[] = [
      { ...P1_GEOCODE[0], address: { ...P1_GEOCODE[0].address!, b_code: '11680' } },
      { ...P1_GEOCODE[0], address: null },
    ];
    expect(pickLegalDong(broken, P1)).toBeNull();
  });

  it('여러 결과면 지번 주소가 장소 지번과 같은 결과를 고른다', () => {
    const other: KakaoAddressResult = {
      ...P1_GEOCODE[0],
      address: {
        ...P1_GEOCODE[0].address!,
        address_name: '서울 강남구 일원동 1',
        b_code: '1168011400',
        region_3depth_name: '일원동',
      },
    };
    expect(pickLegalDong([other, P1_GEOCODE[0]], P1)?.code).toBe('1168010300');
    expect(pickLegalDong([other], P1)?.dongName).toBe('일원동');
  });

  it('좌표는 소수 7자리로 반올림, 숫자가 아니면 null', () => {
    const fill = placeFillValues(place({ y: '37.123456789', x: '' }), null);
    expect(fill.latitude).toBe(37.1234568);
    expect(fill.longitude).toBeNull();
  });
});

describe('legalDongFromRegions', () => {
  it('법정동(B) 첫 항목만', () => {
    const regions: KakaoRegionResult[] = [
      {
        region_type: 'H',
        code: '1168066000',
        region_2depth_name: '강남구',
        region_3depth_name: '개포1동',
      },
      {
        region_type: 'B',
        code: '1168010300',
        region_2depth_name: '강남구',
        region_3depth_name: '개포동',
      },
    ];
    expect(legalDongFromRegions(regions)).toEqual({
      code: '1168010300',
      districtName: '강남구',
      dongName: '개포동',
    });
    expect(legalDongFromRegions([regions[0]])).toBeNull();
  });
});

describe('applyPlaceFill', () => {
  it('8칸만 장소 값으로, 선택 항목은 그대로', () => {
    const current: ApartmentFormValues = {
      ...EMPTY_FORM_VALUES,
      name: '개포자이',
      address: '서울 강남구 개포로 999',
      legalDongCode: '1168010100',
      districtName: '서초구',
      dongName: '역삼동',
      latitude: 37.5,
      longitude: 127.03,
      sourceNote: '직접 씀',
      householdCount: 1000,
      completionYearMonth: '2023-02',
      parkingSpaceCount: null,
    };
    const fill = placeFillValues(P1, pickLegalDong(P1_GEOCODE, P1));
    const next = applyPlaceFill(current, fill);
    for (const field of PLACE_OVERWRITE_FIELDS) expect(next[field]).toEqual(fill[field]);
    expect(next.householdCount).toBe(1000);
    expect(next.completionYearMonth).toBe('2023-02');
    expect(next.parkingSpaceCount).toBeNull();
    expect(current.name).toBe('개포자이');
  });

  it('이전 장소의 법정동을 남기지 않는다', () => {
    const first = applyPlaceFill(
      EMPTY_FORM_VALUES,
      placeFillValues(P1, pickLegalDong(P1_GEOCODE, P1)),
    );
    const second = applyPlaceFill(first, placeFillValues(place({ id: '2' }), null));
    expect(second.legalDongCode).toBe('');
    expect(second.dongName).toBe('');
  });
});

describe('도로명 없는 장소', () => {
  it('주소는 지번, 등록됨 조회 검색어는 null', () => {
    const noRoad = place({ road_address_name: '' });
    expect(placeAddress(noRoad)).toBe('서울 강남구 개포동 189');
    expect(registeredLookupKeyword(noRoad)).toBeNull();
  });

  it('도로명이 있으면 시도를 뗀 도로명 주소', () => {
    expect(registeredLookupKeyword(P1)).toBe('강남구 개포로 310');
    expect(
      registeredLookupKeyword(place({ road_address_name: '서울특별시 강남구 개포로 310' })),
    ).toBe('강남구 개포로 310');
    expect(
      registeredLookupKeyword(place({ road_address_name: '경기 부천시 소사로 1' })),
    ).toBeNull();
  });
});

describe('등록 여부 태그 대상(아파트·주거시설만)', () => {
  const sameBuilding = (id: string, category_name: string, place_name: string) =>
    place({ id, category_name, place_name, road_address_name: '서울 강남구 개포로 310' });

  it('같은 주소의 입출구·관리사무소·중개업소·의원은 조회하지 않고, 아파트·주거시설만 조회한다', () => {
    const arranged = arrangePlaces([
      sameBuilding('gate', '교통,수송 > 교통시설 > 출입구', '개포자이프레지던스 정문'),
      sameBuilding(
        'office',
        '사회,공공기관 > 행정기관 > 관리사무소',
        '개포자이프레지던스 관리사무소',
      ),
      sameBuilding('agent', '부동산 > 부동산서비스 > 부동산중개', '자이공인중개사사무소'),
      sameBuilding('clinic', '의료,건강 > 병원 > 의원', '개포연합의원'),
      P1,
      sameBuilding('officetel', '부동산 > 주거시설 > 오피스텔', '개포 오피스텔'),
    ]);
    const byId = Object.fromEntries(arranged.map((item) => [item.place.id, item]));
    expect(registeredLookupFor(byId['8238425'])).toBe('강남구 개포로 310');
    expect(registeredLookupFor(byId.officetel)).toBe('강남구 개포로 310');
    for (const id of ['gate', 'office', 'agent', 'clinic']) {
      expect(byId[id].kind).toBe('OTHER');
      expect(checksRegistered(byId[id])).toBe(false);
      expect(registeredLookupFor(byId[id])).toBeNull();
    }
  });

  it('서울 밖(선택 불가) 아파트는 조회하지 않는다', () => {
    expect(checksRegistered({ kind: 'APARTMENT', selectable: false })).toBe(false);
    expect(checksRegistered({ kind: 'APARTMENT', selectable: true })).toBe(true);
    expect(checksRegistered({ kind: 'RESIDENTIAL', selectable: true })).toBe(true);
  });

  it('아파트라도 도로명이 없으면 null', () => {
    const [noRoad] = arrangePlaces([place({ road_address_name: '' })]);
    expect(checksRegistered(noRoad)).toBe(true);
    expect(registeredLookupFor(noRoad)).toBeNull();
  });
});

describe('arrangePlaces / classifyPlace', () => {
  it('서울 아파트 → 주거시설 → 그 밖 → 서울 밖(선택 불가)', () => {
    const cafe = place({ id: 'cafe', category_name: '음식점 > 카페', place_name: '카페' });
    const officetel = place({
      id: 'officetel',
      category_name: '부동산 > 주거시설 > 오피스텔',
      place_name: '오피스텔',
    });
    const bucheon = place({
      id: 'bucheon',
      category_name: '부동산 > 주거시설 > 아파트',
      address_name: '경기 부천시 소사구 송내동 1',
      road_address_name: '',
    });
    const arranged = arrangePlaces([cafe, P1, officetel, bucheon]);
    expect(arranged.map((item) => item.place.id)).toEqual([
      '8238425',
      'officetel',
      'cafe',
      'bucheon',
    ]);
    expect(arranged.map((item) => item.selectable)).toEqual([true, true, true, false]);
    expect(arranged[1].categoryLabel).toBe('오피스텔');
    expect(arranged[0].kind).toBe('APARTMENT');
    expect(arranged[2].categoryLabel).toBe('카페');
    expect(arranged[3].seoul).toBe(false);
  });

  it('같은 무리 안은 카카오 순서를 지킨다', () => {
    const a = place({ id: 'a' });
    const b = place({ id: 'b' });
    expect(arrangePlaces([a, b]).map((item) => item.place.id)).toEqual(['a', 'b']);
  });

  it('분류 이름', () => {
    expect(classifyPlace('부동산 > 주거시설 > 아파트')).toEqual({
      kind: 'APARTMENT',
      label: '아파트',
    });
    expect(classifyPlace('부동산 > 주거시설 > 빌라')).toEqual({
      kind: 'RESIDENTIAL',
      label: '빌라',
    });
    expect(classifyPlace('부동산 > 주상복합')).toEqual({ kind: 'RESIDENTIAL', label: '주상복합' });
    expect(classifyPlace('')).toEqual({ kind: 'OTHER', label: '기타' });
  });

  it('서울 주소 판정', () => {
    expect(isSeoulAddress('서울 강남구 개포로 310')).toBe(true);
    expect(isSeoulAddress('서울특별시 강남구')).toBe(true);
    expect(isSeoulAddress('서울')).toBe(true);
    expect(isSeoulAddress('서울숲로 1')).toBe(false);
    expect(isSeoulAddress('경기 성남시')).toBe(false);
    expect(isSeoulAddress(null)).toBe(false);
  });
});

describe('placeSearchKeyword', () => {
  it('동 이름을 앞에 붙이고, 이미 들어 있으면 그대로', () => {
    expect(placeSearchKeyword({ name: '역삼미등록빌', dongName: '역삼동' })).toBe(
      '역삼동 역삼미등록빌',
    );
    expect(placeSearchKeyword({ name: '역삼동 래미안', dongName: '역삼동' })).toBe('역삼동 래미안');
    expect(placeSearchKeyword({ name: '역삼미등록빌' })).toBe('역삼미등록빌');
    expect(placeSearchKeyword({ address: '강남구 역삼로 314' })).toBe('강남구 역삼로 314');
    expect(placeSearchKeyword({ aptSeq: '11680-9999' })).toBeNull();
  });

  it('공백 정리와 100자 제한', () => {
    expect(placeSearchKeyword({ name: '  역삼   미등록빌 ' })).toBe('역삼 미등록빌');
    expect(placeSearchKeyword({ name: '가'.repeat(150) })).toHaveLength(100);
  });
});

describe('addressMatchKey', () => {
  it('시도 표기·괄호 참고를 무시하고 구|도로|번호로 비교', () => {
    expect(addressMatchKey('서울특별시 강남구 개포로 311')).toBe('강남구|개포로|311');
    expect(addressMatchKey('서울 강남구 개포로 311 (개포동)')).toBe('강남구|개포로|311');
    expect(addressMatchKey('서울 강남구 개포로 3110')).not.toBe('강남구|개포로|311');
    expect(addressMatchKey('서울 강남구 개포동 12')).toBeNull();
    expect(addressMatchKey('서울 강남구 테헤란로8길 12-3')).toBe('강남구|테헤란로8길|12-3');
    expect(addressMatchKey(null)).toBeNull();
  });
});

describe('registeredMatches', () => {
  it('도로명 키가 같은 항목만, 이름 힌트까지 같으면 sameName', () => {
    const target = place({
      place_name: '개포 주공 6단지 아파트',
      road_address_name: '서울 강남구 개포로 311',
    });
    const items = [
      { id: 1201, name: '개포주공7단지', address: '서울특별시 강남구 개포로 311' },
      { id: 3382, name: '개포주공6단지', address: '서울특별시 강남구 개포로 311' },
      { id: 9, name: '개포자이', address: '서울특별시 강남구 개포로 3110' },
    ];
    const result = registeredMatches(target, items);
    expect(result.sameName.map((item) => item.id)).toEqual([3382]);
    expect(result.sameAddressOnly.map((item) => item.id)).toEqual([1201]);
  });

  it('도로명이 없으면 비교하지 않는다', () => {
    const result = registeredMatches(place({ road_address_name: '' }), [
      { id: 1, name: '개포자이프레지던스', address: '서울특별시 강남구 개포로 310' },
    ]);
    expect(result).toEqual({ sameName: [], sameAddressOnly: [] });
  });

  it('이름 힌트 키', () => {
    expect(hintNameKey('개포 주공 6단지 아파트')).toBe('개포주공6단지');
    expect(hintNameKey('래미안(역삼) ABC')).toBe('래미안abc');
  });
});

describe('buildPlaceSourceNote', () => {
  it('긴 이름도 500자 이하, 접두·URL 유지, 폼 이름은 200자', () => {
    const long = place({ place_name: '가'.repeat(210) });
    const note = buildPlaceSourceNote(long);
    expect(note.length).toBeLessThanOrEqual(500);
    expect(note.startsWith('카카오맵: ')).toBe(true);
    expect(note.endsWith(`(${long.place_url})`)).toBe(true);
    expect(placeFillValues(long, null).name).toHaveLength(200);

    const huge = place({ place_name: '나'.repeat(600) });
    const hugeNote = buildPlaceSourceNote(huge);
    expect(hugeNote).toHaveLength(500);
    expect(hugeNote.endsWith(`(${huge.place_url})`)).toBe(true);
  });
});
