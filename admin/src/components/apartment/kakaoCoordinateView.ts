/**
 * 아파트 좌표 카카오 지도(KakaoCoordinateMap)의 순수 로직. SDK 를 import 하지 않아 단위 테스트할 수 있습니다.
 * Leaflet CoordinateMapView 의 동작(처음 화면, 클릭·드래그 좌표 소수 7자리, 바깥 좌표 변화 때만 따라가기)을
 * 카카오 지도 레벨로 옮긴 값입니다. 카카오 레벨은 작을수록 가깝고, Leaflet 줌 z 는 대략 레벨 (20 - z) 입니다.
 */

export interface CoordinatePosition {
  latitude: number;
  longitude: number;
}

export interface CoordinateBounds {
  south: number;
  west: number;
  north: number;
  east: number;
}

export interface CoordinateView {
  center: CoordinatePosition;
  level: number;
}

export const COORDINATE_DEFAULT_CENTER: CoordinatePosition = {
  latitude: 37.5665,
  longitude: 126.978,
};
/** 좌표가 없을 때(서울 전체, 다른 관리자 카카오 지도와 같은 레벨) */
export const COORDINATE_DEFAULT_LEVEL = 8;
/** 좌표가 있을 때 처음 레벨(Leaflet 줌 17) */
export const COORDINATE_MARKER_LEVEL = 3;
/** 바깥에서 좌표가 바뀌어 따라갈 때 최소로 맞출 레벨(Leaflet 줌 16) */
export const COORDINATE_FOLLOW_LEVEL = 4;
/** 이보다 멀리 보고 있으면(레벨이 크면) 마커 쪽으로 확대(Leaflet 줌 15 미만) */
export const COORDINATE_FOLLOW_MAX_LEVEL = 5;
/** 화면 가장자리 이 비율 안쪽에 있어야 "보이는" 것으로 봄(Leaflet bounds.pad(-0.15)) */
export const COORDINATE_FOLLOW_INSET = 0.15;

/** 소수 7자리(약 1cm)로 반올림 */
export function roundCoordinate(value: number): number {
  return Math.round(value * 1e7) / 1e7;
}

/** 유한수이고 위도 -90~90, 경도 -180~180 이면 위치, 아니면 null(마커 없음) */
export function coordinatePositionOf(
  latitude: number | null | undefined,
  longitude: number | null | undefined,
): CoordinatePosition | null {
  if (
    typeof latitude !== 'number' ||
    typeof longitude !== 'number' ||
    !Number.isFinite(latitude) ||
    !Number.isFinite(longitude) ||
    Math.abs(latitude) > 90 ||
    Math.abs(longitude) > 180
  )
    return null;
  return { latitude, longitude };
}

/** 편집 가능: 읽기 전용이 아니고 onChange 가 있을 때(Leaflet 과 같은 조건) */
export function isCoordinateEditable(
  readOnly: boolean | undefined,
  onChange: ((latitude: number, longitude: number) => void) | undefined,
): boolean {
  return !readOnly && typeof onChange === 'function';
}

/** 지도 클릭·마커 드래그로 고른 좌표(소수 7자리). 편집 불가면 null(onChange 부르지 않음) */
export function pickedCoordinate(
  latitude: number,
  longitude: number,
  editable: boolean,
): CoordinatePosition | null {
  if (!editable || !Number.isFinite(latitude) || !Number.isFinite(longitude)) return null;
  return { latitude: roundCoordinate(latitude), longitude: roundCoordinate(longitude) };
}

/** 지도를 처음 만들 때 화면: 좌표가 있으면 그 위치 가까이, 없으면 서울 */
export function initialCoordinateView(position: CoordinatePosition | null): CoordinateView {
  return position
    ? { center: { ...position }, level: COORDINATE_MARKER_LEVEL }
    : { center: { ...COORDINATE_DEFAULT_CENTER }, level: COORDINATE_DEFAULT_LEVEL };
}

/** 범위를 사방에서 ratio 만큼 줄인 범위 */
export function insetBounds(bounds: CoordinateBounds, ratio: number): CoordinateBounds {
  const latPad = (bounds.north - bounds.south) * ratio;
  const lngPad = (bounds.east - bounds.west) * ratio;
  return {
    south: bounds.south + latPad,
    west: bounds.west + lngPad,
    north: bounds.north - latPad,
    east: bounds.east - lngPad,
  };
}

export function boundsContain(bounds: CoordinateBounds, position: CoordinatePosition): boolean {
  return (
    position.latitude >= bounds.south &&
    position.latitude <= bounds.north &&
    position.longitude >= bounds.west &&
    position.longitude <= bounds.east
  );
}

/** 마커가 화면 가장자리 15% 안쪽에 보이는지(범위를 못 읽으면 false → 따라감) */
export function isComfortablyVisible(
  bounds: CoordinateBounds | null,
  position: CoordinatePosition,
): boolean {
  return bounds !== null && boundsContain(insetBounds(bounds, COORDINATE_FOLLOW_INSET), position);
}

/**
 * 입력칸·주소 검색 등 바깥에서 좌표가 바뀌었을 때 지도를 옮길지. 멀리 보고 있거나(레벨 5 초과) 마커가 화면 가장자리·밖이면
 * 마커 위치로 옮기고 레벨은 지금과 4 중 가까운 쪽, 아니면 null(드래그·클릭 직후 화면이 튀지 않게).
 */
export function followCoordinateView(input: {
  position: CoordinatePosition | null;
  level: number;
  visible: boolean;
}): CoordinateView | null {
  const { position, level, visible } = input;
  if (!position) return null;
  if (level <= COORDINATE_FOLLOW_MAX_LEVEL && visible) return null;
  return { center: { ...position }, level: Math.min(level, COORDINATE_FOLLOW_LEVEL) };
}
