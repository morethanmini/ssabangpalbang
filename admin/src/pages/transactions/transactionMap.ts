/**
 * 실거래 관리자 화면(미매칭·매칭 검수) 지도의 순수 로직: 마커 묶기(같은 좌표), 화면 범위 계산, 대체 지도 위치.
 * 지도 엔진(카카오·Leaflet)과 무관하게 테스트할 수 있도록 SDK 를 import 하지 않습니다.
 */

export interface MapPosition {
  latitude: number;
  longitude: number;
}

/** origin = 실거래 대표 위치, candidate = 거리 추천 단지, picked = 검색으로 고름·방금 등록·검수 화면 단지 */
export type MapMarkerKind = 'origin' | 'candidate' | 'picked';

/** 묶기 전 한 점(단지 하나 또는 실거래 위치) */
export interface MapPoint extends MapPosition {
  key: string;
  kind: MapMarkerKind;
  /** 표의 순서 번호(없으면 null) */
  order: number | null;
  /** 라벨 첫 줄(단지명·"실거래 위치"). null 이면 점만 그림 */
  name: string | null;
  /** 라벨 둘째 줄(거리·출처) */
  caption: string | null;
  apartmentId: number | null;
}

/** 지도에 그리는 마커(같은 좌표 점을 하나로 묶은 결과) */
export interface MapMarker extends MapPosition {
  key: string;
  kind: MapMarkerKind;
  /** "1" 또는 "1·2"(순서 번호가 없으면 null) */
  badge: string | null;
  /** 단지명을 " · " 로 이음 */
  title: string | null;
  caption: string | null;
  apartmentIds: number[];
  highlighted: boolean;
}

export interface MapBounds {
  south: number;
  west: number;
  north: number;
  east: number;
}

export type MapView =
  | { type: 'default' }
  | { type: 'single'; center: MapPosition }
  | { type: 'fit'; bounds: MapBounds }
  | { type: 'focus'; center: MapPosition };

/** 위도 -90~90, 경도 -180~180 유한수. (0,0)은 좌표 없음으로 봅니다 */
export function isValidPosition(
  latitude: number | null | undefined,
  longitude: number | null | undefined,
): boolean {
  return (
    typeof latitude === 'number' &&
    typeof longitude === 'number' &&
    Number.isFinite(latitude) &&
    Number.isFinite(longitude) &&
    Math.abs(latitude) <= 90 &&
    Math.abs(longitude) <= 180 &&
    !(latitude === 0 && longitude === 0)
  );
}

/** 같은 좌표 판단용 키(소수 7자리 = 약 1cm, 부동소수 오차만 흡수) */
export function positionKey(position: MapPosition): string {
  return `${position.latitude.toFixed(7)},${position.longitude.toFixed(7)}`;
}

function uniqueNonEmpty(values: readonly (string | null)[]): string[] {
  const out: string[] = [];
  for (const value of values) {
    const text = value?.trim();
    if (text && !out.includes(text)) out.push(text);
  }
  return out;
}

/**
 * 같은 좌표의 단지 점을 마커 하나로 묶습니다(이름은 " · " 로, 순서 번호는 "·" 로). 실거래 위치(origin)는 단지와 묶지 않습니다.
 * 좌표가 없는 점은 버리고, 마커 순서는 처음 나온 순서입니다. highlightId 단지가 들어 있는 마커는 강조합니다.
 */
export function groupMapPoints(
  points: readonly MapPoint[],
  highlightId: number | null = null,
): MapMarker[] {
  const groups: { key: string; points: MapPoint[] }[] = [];
  for (const point of points) {
    if (!isValidPosition(point.latitude, point.longitude)) continue;
    const key = `${point.kind === 'origin' ? 'origin' : 'apt'}@${positionKey(point)}`;
    const group = groups.find((item) => item.key === key);
    if (group) group.points.push(point);
    else groups.push({ key, points: [point] });
  }
  return groups.map(({ key, points: members }) => {
    const first = members[0];
    const orders = [...new Set(members.map((p) => p.order).filter((o): o is number => o !== null))];
    const names = uniqueNonEmpty(members.map((p) => p.name));
    const captions = uniqueNonEmpty(members.map((p) => p.caption));
    const apartmentIds = [
      ...new Set(members.map((p) => p.apartmentId).filter((id): id is number => id !== null)),
    ];
    const kind: MapMarkerKind =
      first.kind === 'origin'
        ? 'origin'
        : members.some((p) => p.kind === 'candidate')
          ? 'candidate'
          : 'picked';
    return {
      key,
      kind,
      latitude: first.latitude,
      longitude: first.longitude,
      badge: orders.length > 0 ? orders.join('·') : null,
      title: names.length > 0 ? names.join(' · ') : null,
      caption: captions.length > 0 ? captions.join(' · ') : null,
      apartmentIds,
      highlighted: highlightId !== null && apartmentIds.includes(highlightId),
    };
  });
}

/** 위치들을 모두 담는 범위(없으면 null) */
export function boundsOf(positions: readonly MapPosition[]): MapBounds | null {
  const valid = positions.filter((p) => isValidPosition(p.latitude, p.longitude));
  if (valid.length === 0) return null;
  return valid.reduce<MapBounds>(
    (acc, p) => ({
      south: Math.min(acc.south, p.latitude),
      west: Math.min(acc.west, p.longitude),
      north: Math.max(acc.north, p.latitude),
      east: Math.max(acc.east, p.longitude),
    }),
    {
      south: valid[0].latitude,
      west: valid[0].longitude,
      north: valid[0].latitude,
      east: valid[0].longitude,
    },
  );
}

/**
 * 지도 화면: 강조 마커가 있으면 그 단지 중심(focus), 아니면 마커가 모두 보이게(fit). 마커가 한 곳뿐이면 그 위치(single),
 * 하나도 없으면 기본(서울).
 */
export function mapViewOf(markers: readonly MapMarker[]): MapView {
  const focused = markers.find((marker) => marker.highlighted);
  if (focused) return { type: 'focus', center: pick(focused) };
  const bounds = boundsOf(markers);
  if (!bounds) return { type: 'default' };
  if (bounds.south === bounds.north && bounds.west === bounds.east)
    return { type: 'single', center: { latitude: bounds.south, longitude: bounds.west } };
  return { type: 'fit', bounds };
}

/** 화면 이동을 다시 할지 정하는 키(같은 화면이면 같은 문자열 → 사용자가 옮긴 지도를 되돌리지 않음) */
export function mapViewKey(view: MapView): string {
  switch (view.type) {
    case 'default':
      return 'default';
    case 'single':
    case 'focus':
      return `${view.type}:${positionKey(view.center)}`;
    case 'fit':
      return `fit:${positionKey({ latitude: view.bounds.south, longitude: view.bounds.west })}:${positionKey({ latitude: view.bounds.north, longitude: view.bounds.east })}`;
  }
}

/** 대체 지도(Leaflet, 마커 하나)에 보일 위치: 강조 → 실거래 위치 → 첫 마커 */
export function fallbackPosition(markers: readonly MapMarker[]): MapPosition | null {
  const chosen =
    markers.find((marker) => marker.highlighted) ??
    markers.find((marker) => marker.kind === 'origin') ??
    markers[0];
  return chosen ? pick(chosen) : null;
}

/**
 * 라벨 없는 점 마커 하나(매칭 검수 화면 단지 카드, 기존 Leaflet 읽기 전용 지도와 같은 표시). 좌표가 없으면 [](지도는 기본 위치).
 */
export function singlePointMarkers(
  latitude: number | null | undefined,
  longitude: number | null | undefined,
): MapMarker[] {
  return groupMapPoints([
    {
      key: 'point',
      kind: 'candidate',
      latitude: latitude as number,
      longitude: longitude as number,
      order: null,
      name: null,
      caption: null,
      apartmentId: null,
    },
  ]);
}

function pick(position: MapPosition): MapPosition {
  return { latitude: position.latitude, longitude: position.longitude };
}
