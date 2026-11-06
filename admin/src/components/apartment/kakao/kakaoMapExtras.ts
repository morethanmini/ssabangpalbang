import type { KakaoLatLng, KakaoLatLngBounds, KakaoMap, KakaoMaps } from './kakaoTypes';

/**
 * kakaoTypes(등록 화면 장소 검색용 최소 타입)에 없는 SDK API 중 관리자 지도(실거래·아파트 좌표)가 같이 쓰는 것만
 * 선택 속성으로 선언합니다. SDK 버전에 따라 없을 수 있으니 쓰기 전에 있는지 확인합니다.
 * kakaoTypes 를 바꾸지 않으려고(장소 검색 지도 동작 그대로) 따로 둡니다.
 */

export interface KakaoCustomOverlay {
  setMap(map: KakaoMap | null): void;
}

export interface KakaoCustomOverlayOptions {
  position: KakaoLatLng;
  content: HTMLElement;
  map?: KakaoMap;
  xAnchor?: number;
  yAnchor?: number;
  zIndex?: number;
  clickable?: boolean;
}

export interface KakaoMapsWithExtras extends KakaoMaps {
  CustomOverlay?: new (options: KakaoCustomOverlayOptions) => KakaoCustomOverlay;
  ZoomControl?: new () => object;
  ControlPosition?: { RIGHT: number };
}

interface KakaoMapWithControls extends KakaoMap {
  addControl?: (control: object, position: number) => void;
}

interface KakaoLatLngBoundsWithCorners extends KakaoLatLngBounds {
  getSouthWest?: () => KakaoLatLng;
  getNorthEast?: () => KakaoLatLng;
}

/** 오른쪽에 확대·축소 버튼을 붙입니다(SDK 에 없으면 아무것도 하지 않음). */
export function addKakaoZoomControl(maps: KakaoMaps, map: KakaoMap): void {
  const extras = maps as KakaoMapsWithExtras;
  const target = map as KakaoMapWithControls;
  if (extras.ZoomControl && extras.ControlPosition && target.addControl)
    target.addControl(new extras.ZoomControl(), extras.ControlPosition.RIGHT);
}

/** 지도 범위를 숫자로(남서·북동 꼭짓점을 못 읽으면 null) */
export function kakaoBoundsBox(
  bounds: KakaoLatLngBounds,
): { south: number; west: number; north: number; east: number } | null {
  const corners = bounds as KakaoLatLngBoundsWithCorners;
  if (!corners.getSouthWest || !corners.getNorthEast) return null;
  const sw = corners.getSouthWest();
  const ne = corners.getNorthEast();
  return { south: sw.getLat(), west: sw.getLng(), north: ne.getLat(), east: ne.getLng() };
}
