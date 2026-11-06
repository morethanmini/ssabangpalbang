import { Button, Flex, Skeleton, Typography } from 'antd';
import { useEffect, useMemo, useRef, useState } from 'react';

import { BRAND, SOFT_SHADOW } from '@/brand';
import { CoordinateMap } from '@/components/apartment/CoordinateMap';
import type {
  KakaoLatLng,
  KakaoMap,
  KakaoMaps,
  KakaoNamespace,
} from '@/components/apartment/kakao/kakaoTypes';
import { useKakaoMaps } from '@/components/apartment/kakao/useKakaoMaps';

import {
  fallbackPosition,
  mapViewKey,
  mapViewOf,
  type MapMarker,
  type MapMarkerKind,
  type MapView,
} from './transactionMap';

/**
 * 실거래 관리자 화면(미매칭 작업·매칭 검수) 읽기 전용 카카오 지도. 여러 마커(라벨 포함)를 그리고,
 * 강조 마커가 있으면 그 단지 중심, 없으면 마커가 모두 보이게 맞춥니다(transactionMap.mapViewOf).
 * SDK 는 공용 로더(useKakaoMaps·VITE_KAKAO_MAP_APP_KEY)를 그대로 쓰고, 키가 없거나 로드에 실패하면
 * 기존 Leaflet CoordinateMap(읽기 전용, 마커 하나)으로 대체합니다. 카카오 로고·저작권 표기는 SDK 가 그리는 그대로 둡니다.
 */

const SEOUL_CITY_HALL = { latitude: 37.5665, longitude: 126.978 };
const DEFAULT_LEVEL = 8;
const FOCUS_LEVEL = 3;
/** setBounds 여백(위·오른쪽·아래·왼쪽 px). 위는 마커 라벨이 잘리지 않게 넓게 */
const FIT_PADDING = [90, 50, 30, 50] as const;

const KIND_COLORS: Record<MapMarkerKind, string> = {
  origin: BRAND.warning,
  candidate: BRAND.primary,
  picked: BRAND.info,
};

const TEXTS = {
  fallback: '카카오 지도를 불러오지 못해 한 위치만 보여요.',
  retry: '카카오 지도 다시 불러오기',
} as const;

// kakaoTypes(공용, 수정 금지)에 없는 SDK API 만 이 파일에서 최소로 선언합니다.
interface KakaoCustomOverlay {
  setMap(map: KakaoMap | null): void;
}

interface KakaoCustomOverlayOptions {
  position: KakaoLatLng;
  content: HTMLElement;
  map?: KakaoMap;
  xAnchor?: number;
  yAnchor?: number;
  zIndex?: number;
  clickable?: boolean;
}

interface MapsWithExtras extends KakaoMaps {
  CustomOverlay?: new (options: KakaoCustomOverlayOptions) => KakaoCustomOverlay;
  ZoomControl?: new () => object;
  ControlPosition?: { RIGHT: number };
}

interface MapWithControls extends KakaoMap {
  addControl?: (control: object, position: number) => void;
}

export interface TransactionKakaoMapProps {
  markers: readonly MapMarker[];
  height?: number;
}

export function TransactionKakaoMap({ markers, height = 320 }: TransactionKakaoMapProps) {
  const kakaoState = useKakaoMaps();

  if (kakaoState.status === 'ready')
    return <KakaoMarkersMap kakao={kakaoState.kakao} markers={markers} height={height} />;
  if (kakaoState.status === 'loading')
    return <Skeleton.Node active style={{ width: '100%', height }} />;

  const position = fallbackPosition(markers);
  return (
    <Flex vertical gap={6}>
      <CoordinateMap
        latitude={position?.latitude}
        longitude={position?.longitude}
        readOnly
        height={height}
      />
      {(markers.length > 1 || kakaoState.status === 'failed') && (
        <Flex gap={8} align="center" wrap>
          {markers.length > 1 && (
            <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
              {TEXTS.fallback}
            </Typography.Text>
          )}
          {kakaoState.status === 'failed' && (
            <Button size="small" type="link" onClick={kakaoState.retry} style={{ padding: 0 }}>
              {TEXTS.retry}
            </Button>
          )}
        </Flex>
      )}
    </Flex>
  );
}

function KakaoMarkersMap({
  kakao,
  markers,
  height,
}: {
  kakao: KakaoNamespace;
  markers: readonly MapMarker[];
  height: number;
}) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<KakaoMap | null>(null);
  const [map, setMap] = useState<KakaoMap | null>(null);

  // 마커·화면은 값이 바뀔 때만 다시 그립니다(렌더마다 새 배열이 와도 지도를 되돌리지 않게).
  const markersKey = JSON.stringify(markers);
  const stableMarkers = useMemo<MapMarker[]>(() => JSON.parse(markersKey), [markersKey]);
  const view = useMemo(() => mapViewOf(stableMarkers), [stableMarkers]);
  const viewKey = mapViewKey(view);
  const latestView = useRef<MapView>(view);
  useEffect(() => {
    latestView.current = view;
  });

  // 지도 만들기(StrictMode 재실행에도 같은 지도) + 확대·축소 버튼 + 크기 변화 → relayout
  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    const maps = kakao.maps as MapsWithExtras;
    if (!mapRef.current) {
      const current = new maps.Map(container, {
        center: new maps.LatLng(SEOUL_CITY_HALL.latitude, SEOUL_CITY_HALL.longitude),
        level: DEFAULT_LEVEL,
      }) as MapWithControls;
      if (maps.ZoomControl && maps.ControlPosition && current.addControl)
        current.addControl(new maps.ZoomControl(), maps.ControlPosition.RIGHT);
      mapRef.current = current;
    }
    const current = mapRef.current;
    setMap(current);
    const observer = new ResizeObserver(() => current.relayout());
    observer.observe(container);
    current.relayout();
    return () => observer.disconnect();
  }, [kakao]);

  // 마커(라벨 오버레이). CustomOverlay 가 없으면 기본 마커 + title 로 대체
  useEffect(() => {
    if (!map) return;
    const maps = kakao.maps as MapsWithExtras;
    const removers: (() => void)[] = [];
    for (const marker of stableMarkers) {
      const position = new maps.LatLng(marker.latitude, marker.longitude);
      const zIndex = marker.highlighted ? 30 : marker.kind === 'origin' ? 20 : 10;
      if (maps.CustomOverlay) {
        const labeled = Boolean(marker.title || marker.badge || marker.caption);
        const overlay = new maps.CustomOverlay({
          position,
          content: labeled ? labeledMarkerElement(marker) : dotMarkerElement(marker),
          map,
          xAnchor: 0.5,
          yAnchor: labeled ? 1 : 0.5,
          zIndex,
        });
        removers.push(() => overlay.setMap(null));
      } else {
        const fallback = new maps.Marker({
          position,
          map,
          title: [marker.badge, marker.title, marker.caption].filter(Boolean).join(' '),
          zIndex,
        });
        removers.push(() => fallback.setMap(null));
      }
    }
    return () => removers.forEach((remove) => remove());
  }, [kakao, map, stableMarkers]);

  // 화면: 강조 단지 중심 / 전체가 보이게 / 한 곳 / 기본(서울). viewKey 가 바뀔 때만 옮깁니다.
  useEffect(() => {
    if (!map) return;
    applyView(kakao.maps, map, latestView.current);
  }, [kakao, map, viewKey]);

  return (
    <div
      ref={containerRef}
      style={{
        width: '100%',
        height,
        borderRadius: 12,
        overflow: 'hidden',
        border: `1px solid ${BRAND.border}`,
      }}
    />
  );
}

function applyView(maps: KakaoMaps, map: KakaoMap, view: MapView) {
  switch (view.type) {
    case 'default':
      map.setLevel(DEFAULT_LEVEL);
      map.setCenter(new maps.LatLng(SEOUL_CITY_HALL.latitude, SEOUL_CITY_HALL.longitude));
      return;
    case 'single':
    case 'focus':
      map.setLevel(FOCUS_LEVEL);
      map.setCenter(new maps.LatLng(view.center.latitude, view.center.longitude));
      return;
    case 'fit': {
      const bounds = new maps.LatLngBounds(
        new maps.LatLng(view.bounds.south, view.bounds.west),
        new maps.LatLng(view.bounds.north, view.bounds.east),
      );
      map.setBounds(bounds, ...FIT_PADDING);
      // 아주 가까운 두 점이면 지나치게 확대되지 않게
      if (map.getLevel() < 2) map.setLevel(2);
    }
  }
}

/** 라벨 없는 점 마커(검수 화면, 기존 Leaflet 점 마커와 같은 모양) */
function dotMarkerElement(marker: MapMarker): HTMLElement {
  const dot = document.createElement('div');
  Object.assign(dot.style, {
    width: '22px',
    height: '22px',
    borderRadius: '50%',
    background: KIND_COLORS[marker.kind],
    border: `3px solid ${BRAND.surface}`,
    boxShadow: SOFT_SHADOW,
    boxSizing: 'border-box',
  });
  return dot;
}

/** 라벨 마커: 말풍선(순서 번호 + 이름, 둘째 줄 거리·출처) + 꼬리 + 점. 글자는 textContent 로만 넣습니다 */
function labeledMarkerElement(marker: MapMarker): HTMLElement {
  const color = KIND_COLORS[marker.kind];
  const root = document.createElement('div');
  Object.assign(root.style, {
    display: 'flex',
    flexDirection: 'column',
    alignItems: 'center',
    // 점의 가운데가 좌표에 오도록(yAnchor 1 = 맨 아래) 점 반지름만큼 내림
    transform: 'translateY(7px)',
    pointerEvents: 'none',
  });

  const bubble = document.createElement('div');
  Object.assign(bubble.style, {
    background: marker.highlighted ? BRAND.softGreen : BRAND.surface,
    border: `${marker.highlighted ? 2.5 : 1.5}px solid ${color}`,
    borderRadius: '10px',
    padding: '4px 8px',
    boxShadow: SOFT_SHADOW,
    maxWidth: '240px',
    fontSize: '12px',
    lineHeight: '1.35',
    color: BRAND.text,
    whiteSpace: 'normal',
    wordBreak: 'keep-all',
  });

  const head = document.createElement('div');
  Object.assign(head.style, { display: 'flex', alignItems: 'center', gap: '6px' });
  if (marker.badge) {
    const badge = document.createElement('span');
    badge.textContent = marker.badge;
    Object.assign(badge.style, {
      flex: 'none',
      minWidth: '20px',
      height: '20px',
      padding: '0 5px',
      borderRadius: '10px',
      background: color,
      color: BRAND.surface,
      fontWeight: '800',
      display: 'inline-flex',
      alignItems: 'center',
      justifyContent: 'center',
      boxSizing: 'border-box',
    });
    head.appendChild(badge);
  }
  if (marker.title) {
    const title = document.createElement('span');
    title.textContent = marker.title;
    Object.assign(title.style, {
      fontWeight: marker.highlighted ? '800' : '700',
      color: marker.kind === 'origin' ? color : BRAND.text,
    });
    head.appendChild(title);
  }
  bubble.appendChild(head);
  if (marker.caption) {
    const caption = document.createElement('div');
    caption.textContent = marker.caption;
    Object.assign(caption.style, { color: BRAND.label, fontWeight: '600', marginTop: '1px' });
    bubble.appendChild(caption);
  }

  const stem = document.createElement('div');
  Object.assign(stem.style, { width: '2px', height: '8px', background: color });
  const dot = document.createElement('div');
  Object.assign(dot.style, {
    width: '14px',
    height: '14px',
    borderRadius: '50%',
    background: color,
    border: `2px solid ${BRAND.surface}`,
    boxShadow: SOFT_SHADOW,
    boxSizing: 'border-box',
  });

  root.append(bubble, stem, dot);
  return root;
}
