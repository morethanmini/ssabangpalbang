/**
 * 카카오 지도 웹 JavaScript SDK(v2, libraries=services) 중 관리자 등록 화면이 쓰는 API 만 최소로 선언합니다.
 * 새 npm 의존성(kakao.maps.d.ts 등) 없이 쓰려는 로컬 타입이라, 쓰는 API 가 늘면 여기에 더합니다.
 * 좌표 주의: 장소·주소 결과의 x 는 경도, y 는 위도(문자열)이고, LatLng 생성자는 (위도, 경도) 순서입니다.
 */

export interface KakaoLatLng {
  getLat(): number;
  getLng(): number;
}

export interface KakaoLatLngBounds {
  extend(latlng: KakaoLatLng): void;
  contain(latlng: KakaoLatLng): boolean;
  isEmpty(): boolean;
}

export interface KakaoSize {
  readonly width: number;
  readonly height: number;
}

export interface KakaoPoint {
  readonly x: number;
  readonly y: number;
}

// 속을 쓰지 않는 SDK 객체라 다른 빈 타입과 섞이지 않게 표식 필드만 둡니다.
export interface KakaoMarkerImage {
  readonly __kakaoMarkerImage?: never;
}

export interface KakaoMapOptions {
  center: KakaoLatLng;
  level?: number;
}

export interface KakaoMap {
  setCenter(latlng: KakaoLatLng): void;
  getCenter(): KakaoLatLng;
  setLevel(level: number, options?: { animate?: boolean | { duration: number } }): void;
  getLevel(): number;
  panTo(latlng: KakaoLatLng): void;
  setBounds(
    bounds: KakaoLatLngBounds,
    paddingTop?: number,
    paddingRight?: number,
    paddingBottom?: number,
    paddingLeft?: number,
  ): void;
  getBounds(): KakaoLatLngBounds;
  relayout(): void;
  setDraggable(draggable: boolean): void;
  setZoomable(zoomable: boolean): void;
}

export interface KakaoMarkerOptions {
  position: KakaoLatLng;
  map?: KakaoMap;
  image?: KakaoMarkerImage;
  title?: string;
  draggable?: boolean;
  clickable?: boolean;
  zIndex?: number;
  opacity?: number;
}

export interface KakaoMarker {
  setMap(map: KakaoMap | null): void;
  setPosition(latlng: KakaoLatLng): void;
  getPosition(): KakaoLatLng;
  setDraggable(draggable: boolean): void;
  setZIndex(zIndex: number): void;
  setOpacity(opacity: number): void;
}

export interface KakaoMouseEvent {
  latLng: KakaoLatLng;
}

/** 장소 검색 결과(keywordSearch). 쓰는 필드만 */
export interface KakaoPlace {
  id: string;
  place_name: string;
  /** 예: '부동산 > 주거시설 > 아파트' */
  category_name: string;
  /** 지번 주소 */
  address_name: string;
  /** 도로명 주소(없으면 빈 문자열) */
  road_address_name: string;
  /** 경도(문자열) */
  x: string;
  /** 위도(문자열) */
  y: string;
  place_url: string;
}

/** 주소 검색 결과(Geocoder.addressSearch). address 는 지번 주소 정보(null 가능) */
export interface KakaoAddressResult {
  address_name: string;
  x?: string;
  y?: string;
  address: {
    address_name: string;
    b_code: string;
    region_1depth_name: string;
    region_2depth_name: string;
    /** 법정동 */
    region_3depth_name: string;
    /** 행정동(쓰지 않음) */
    region_3depth_h_name?: string;
  } | null;
  road_address: { address_name: string } | null;
}

/** 좌표 → 행정구역(Geocoder.coord2RegionCode). region_type 'B' 법정동, 'H' 행정동 */
export interface KakaoRegionResult {
  region_type: 'B' | 'H' | string;
  code: string;
  address_name?: string;
  region_1depth_name?: string;
  region_2depth_name: string;
  region_3depth_name: string;
}

export type KakaoServiceStatus = 'OK' | 'ZERO_RESULT' | 'ERROR';

export interface KakaoPlacesSearchOptions {
  bounds?: KakaoLatLngBounds;
  size?: number;
  page?: number;
}

export interface KakaoPlaces {
  keywordSearch(
    keyword: string,
    callback: (data: KakaoPlace[], status: KakaoServiceStatus, pagination: unknown) => void,
    options?: KakaoPlacesSearchOptions,
  ): void;
}

export interface KakaoGeocoder {
  addressSearch(
    address: string,
    callback: (result: KakaoAddressResult[], status: KakaoServiceStatus) => void,
  ): void;
  coord2RegionCode(
    longitude: number,
    latitude: number,
    callback: (result: KakaoRegionResult[], status: KakaoServiceStatus) => void,
  ): void;
}

export interface KakaoServices {
  Places: new () => KakaoPlaces;
  Geocoder: new () => KakaoGeocoder;
  Status: { OK: KakaoServiceStatus; ZERO_RESULT: KakaoServiceStatus; ERROR: KakaoServiceStatus };
}

/** kakao.maps.event 의 리스너 대상(지도·마커) */
export type KakaoEventTarget = KakaoMap | KakaoMarker;

export interface KakaoMaps {
  /** autoload=false 일 때 지도 코드를 받은 뒤 콜백 */
  load(callback: () => void): void;
  Map: new (container: HTMLElement, options: KakaoMapOptions) => KakaoMap;
  LatLng: new (latitude: number, longitude: number) => KakaoLatLng;
  LatLngBounds: new (sw?: KakaoLatLng, ne?: KakaoLatLng) => KakaoLatLngBounds;
  Marker: new (options: KakaoMarkerOptions) => KakaoMarker;
  MarkerImage: new (
    src: string,
    size: KakaoSize,
    options?: { offset?: KakaoPoint },
  ) => KakaoMarkerImage;
  Size: new (width: number, height: number) => KakaoSize;
  Point: new (x: number, y: number) => KakaoPoint;
  event: {
    addListener(target: KakaoEventTarget, type: string, handler: (...args: never[]) => void): void;
    removeListener(
      target: KakaoEventTarget,
      type: string,
      handler: (...args: never[]) => void,
    ): void;
  };
  /** 로드 뒤에만 있음(libraries=services). 없으면 SDK_MISSING 으로 실패 처리 */
  services: KakaoServices;
}

export interface KakaoNamespace {
  maps: KakaoMaps;
}

declare global {
  interface Window {
    kakao?: KakaoNamespace;
  }
}
