import { describe, expect, it } from 'vitest';

import {
  boundsOf,
  fallbackPosition,
  groupMapPoints,
  isValidPosition,
  mapViewKey,
  mapViewOf,
  singlePointMarkers,
  type MapPoint,
} from './transactionMap';

const point = (patch: Partial<MapPoint>): MapPoint => ({
  key: 'p',
  kind: 'candidate',
  latitude: 37.55,
  longitude: 126.86,
  order: null,
  name: null,
  caption: null,
  apartmentId: null,
  ...patch,
});

describe('좌표 확인', () => {
  it('유한수·범위 안만 좌표로 본다((0,0)·null·NaN 제외)', () => {
    expect(isValidPosition(37.5, 127)).toBe(true);
    expect(isValidPosition(null, 127)).toBe(false);
    expect(isValidPosition(37.5, undefined)).toBe(false);
    expect(isValidPosition(Number.NaN, 127)).toBe(false);
    expect(isValidPosition(0, 0)).toBe(false);
    expect(isValidPosition(91, 127)).toBe(false);
  });
});

describe('같은 좌표 묶기', () => {
  it('좌표가 완전히 같은 단지는 마커 하나에 이름·순서를 함께', () => {
    const markers = groupMapPoints([
      point({ key: 'a', order: 1, name: '등촌8단지주공아파트', caption: '66m', apartmentId: 8 }),
      point({ key: 'b', order: 2, name: '등촌주공7단지', caption: '66m', apartmentId: 7 }),
    ]);
    expect(markers).toHaveLength(1);
    expect(markers[0]).toMatchObject({
      kind: 'candidate',
      badge: '1·2',
      title: '등촌8단지주공아파트 · 등촌주공7단지',
      caption: '66m',
      apartmentIds: [8, 7],
      highlighted: false,
    });
  });

  it('부동소수 오차(소수 8자리 이하)는 같은 좌표로, 1m 쯤 다르면 따로', () => {
    expect(
      groupMapPoints([
        point({ apartmentId: 1, latitude: 37.5531 }),
        point({ apartmentId: 2, latitude: 37.553100000001 }),
      ]),
    ).toHaveLength(1);
    expect(
      groupMapPoints([
        point({ apartmentId: 1, latitude: 37.5531 }),
        point({ apartmentId: 2, latitude: 37.55311 }),
      ]),
    ).toHaveLength(2);
  });

  it('실거래 위치는 같은 좌표의 단지와 묶지 않는다', () => {
    const markers = groupMapPoints([
      point({ key: 'origin', kind: 'origin', name: '실거래 위치' }),
      point({ order: 1, name: 'A단지', apartmentId: 1 }),
    ]);
    expect(markers.map((marker) => marker.kind)).toEqual(['origin', 'candidate']);
  });

  it('거리 추천과 검색 단지가 겹치면 candidate, 다른 둘째 줄은 이어 붙인다', () => {
    const [marker] = groupMapPoints([
      point({ kind: 'picked', order: 3, name: 'C', caption: '검색으로 고름', apartmentId: 3 }),
      point({ kind: 'candidate', order: 1, name: 'A', caption: '55m', apartmentId: 1 }),
    ]);
    expect(marker).toMatchObject({
      kind: 'candidate',
      badge: '3·1',
      title: 'C · A',
      caption: '검색으로 고름 · 55m',
    });
  });

  it('좌표 없는 점은 버리고, 고른 단지가 든 마커를 강조한다', () => {
    const markers = groupMapPoints(
      [
        point({ apartmentId: 1, latitude: Number.NaN }),
        point({ apartmentId: 2, longitude: 126.9 }),
        point({ apartmentId: 3, longitude: 126.95 }),
      ],
      3,
    );
    expect(markers.map((marker) => [marker.apartmentIds, marker.highlighted])).toEqual([
      [[2], false],
      [[3], true],
    ]);
  });
});

describe('범위·화면', () => {
  it('모든 위치를 담는 범위', () => {
    expect(
      boundsOf([
        { latitude: 37.5, longitude: 127.1 },
        { latitude: 37.6, longitude: 126.9 },
        { latitude: Number.NaN, longitude: 0 },
      ]),
    ).toEqual({ south: 37.5, west: 126.9, north: 37.6, east: 127.1 });
    expect(boundsOf([])).toBeNull();
  });

  it('처음에는 전체가 보이게(fit), 고르면 그 단지 중심(focus)', () => {
    const points = [
      point({ key: 'origin', kind: 'origin', latitude: 37.5535, longitude: 126.8615 }),
      point({ apartmentId: 1, latitude: 37.5531, longitude: 126.8611 }),
      point({ apartmentId: 2, latitude: 37.554, longitude: 126.862 }),
    ];
    expect(mapViewOf(groupMapPoints(points))).toEqual({
      type: 'fit',
      bounds: { south: 37.5531, west: 126.8611, north: 37.554, east: 126.862 },
    });
    expect(mapViewOf(groupMapPoints(points, 2))).toEqual({
      type: 'focus',
      center: { latitude: 37.554, longitude: 126.862 },
    });
  });

  it('한 곳뿐이면 single, 없으면 default', () => {
    expect(mapViewOf(groupMapPoints([point({ kind: 'origin' })]))).toEqual({
      type: 'single',
      center: { latitude: 37.55, longitude: 126.86 },
    });
    expect(mapViewOf([])).toEqual({ type: 'default' });
  });

  it('화면 키는 같은 화면이면 같고 대상이 바뀌면 다르다', () => {
    const points = [point({ apartmentId: 1 }), point({ apartmentId: 2, longitude: 126.9 })];
    const fit = mapViewKey(mapViewOf(groupMapPoints(points)));
    expect(mapViewKey(mapViewOf(groupMapPoints([...points])))).toBe(fit);
    expect(mapViewKey(mapViewOf(groupMapPoints(points, 1)))).not.toBe(fit);
    expect(mapViewKey(mapViewOf(groupMapPoints(points, 1)))).not.toBe(
      mapViewKey(mapViewOf(groupMapPoints(points, 2))),
    );
  });

  it('대체 지도 위치: 강조 → 실거래 위치 → 첫 마커', () => {
    const points = [
      point({ apartmentId: 1, longitude: 126.9 }),
      point({ key: 'origin', kind: 'origin', longitude: 126.8 }),
      point({ apartmentId: 2, longitude: 127.0 }),
    ];
    expect(fallbackPosition(groupMapPoints(points, 2))?.longitude).toBe(127.0);
    expect(fallbackPosition(groupMapPoints(points))?.longitude).toBe(126.8);
    expect(fallbackPosition(groupMapPoints([points[0]]))?.longitude).toBe(126.9);
    expect(fallbackPosition([])).toBeNull();
  });
});

describe('검수 화면 점 마커', () => {
  it('좌표가 있으면 라벨 없는 점 하나, 없으면 빈 목록(기본 위치)', () => {
    expect(singlePointMarkers(37.5, 127)).toEqual([
      expect.objectContaining({ badge: null, title: null, caption: null, latitude: 37.5 }),
    ]);
    expect(singlePointMarkers(null, null)).toEqual([]);
  });
});
