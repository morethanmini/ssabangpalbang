import { describe, expect, it } from 'vitest';

import { gapMapMarkers, type PickedDetail } from './gapMap';
import { collectCandidates } from './groupSummary';
import { makeDeungchonGroup, makeGeoCandidate, makeRecommendation } from './testFixtures';

const noDetail = () => null;

describe('미매칭 작업 화면 지도 마커', () => {
  it('실거래 위치 + 거리 추천 단지(이름·거리, 순서 배지 없음)', () => {
    const data = makeRecommendation({
      candidates: [
        makeGeoCandidate(),
        makeGeoCandidate({
          rank: 2,
          apartmentId: 4746,
          name: '등촌주공1단지',
          latitude: 37.5545,
          longitude: 126.8625,
          distanceMeters: 140,
        }),
      ],
    });
    const entries = collectCandidates({
      group: makeDeungchonGroup(),
      geo: data.candidates,
      searchedId: null,
      registeredId: null,
    });
    const markers = gapMapMarkers({
      geocode: data.geocode,
      entries,
      pickedDetail: noDetail,
      targetId: null,
    });
    expect(markers.map((m) => [m.kind, m.badge, m.title, m.caption])).toEqual([
      ['origin', null, '실거래 위치', null],
      ['candidate', null, '등촌주공2단지', '55m'],
      ['candidate', null, '등촌주공1단지', '140m'],
    ]);
    expect(markers[0]).toMatchObject({ latitude: 37.5535, longitude: 126.8615 });
  });

  it('좌표가 같은 단지(등촌 7·8단지)는 마커 하나에 이름을 함께', () => {
    const same = { latitude: 37.5561, longitude: 126.8589, distanceMeters: 66 };
    const geo = [
      makeGeoCandidate({ rank: 1, apartmentId: 8, name: '등촌8단지주공아파트', ...same }),
      makeGeoCandidate({ rank: 2, apartmentId: 7, name: '등촌주공7단지', ...same }),
    ];
    const entries = collectCandidates({
      group: makeDeungchonGroup(),
      geo,
      searchedId: null,
      registeredId: null,
    });
    const markers = gapMapMarkers({
      geocode: makeRecommendation().geocode,
      entries,
      pickedDetail: noDetail,
      targetId: 7,
    });
    expect(markers).toHaveLength(2);
    expect(markers[1]).toMatchObject({
      badge: null,
      title: '등촌8단지주공아파트 · 등촌주공7단지',
      caption: '66m',
      highlighted: true,
    });
  });

  it('검색으로 고름·방금 등록은 상세 좌표가 있을 때만, 둘째 줄에 출처', () => {
    const data = makeRecommendation({ candidates: [makeGeoCandidate()] });
    const entries = collectCandidates({
      group: makeDeungchonGroup(),
      geo: data.candidates,
      searchedId: 5001,
      registeredId: 5002,
    });
    const details: Record<number, PickedDetail> = {
      5001: { latitude: 37.56, longitude: 126.87, name: '검색단지' },
    };
    const markers = gapMapMarkers({
      geocode: data.geocode,
      entries,
      pickedDetail: (id) => details[id],
      targetId: 5001,
    });
    expect(markers.map((m) => [m.kind, m.badge, m.title, m.caption, m.highlighted])).toEqual([
      ['origin', null, '실거래 위치', null, false],
      ['candidate', null, '등촌주공2단지', '55m', false],
      ['picked', null, '검색단지', '검색으로 고름', true],
    ]);
  });

  it('추천 응답이 없고(NOT_GEOCODED 등) 고른 단지 좌표도 없으면 마커 없음 → 지도 대신 안내만', () => {
    const entries = collectCandidates({
      group: makeDeungchonGroup(),
      geo: [],
      searchedId: 5001,
      registeredId: null,
    });
    expect(
      gapMapMarkers({
        geocode: null,
        entries,
        pickedDetail: () => ({ latitude: Number.NaN, longitude: 0, name: 'X' }),
        targetId: 5001,
      }),
    ).toEqual([]);
  });

  it('상세 이름이 비면 #id 로 표시', () => {
    const entries = collectCandidates({
      group: makeDeungchonGroup(),
      geo: [],
      searchedId: null,
      registeredId: 5002,
    });
    const [marker] = gapMapMarkers({
      geocode: null,
      entries,
      pickedDetail: () => ({ latitude: 37.5, longitude: 127, name: ' ' }),
      targetId: null,
    });
    expect(marker).toMatchObject({ kind: 'picked', title: '#5002', caption: '방금 등록' });
  });
});
