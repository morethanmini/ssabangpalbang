import 'leaflet/dist/leaflet.css';

import L from 'leaflet';
import { useEffect, useMemo } from 'react';
import { MapContainer, Marker, TileLayer, useMap, useMapEvents } from 'react-leaflet';

import { BRAND, SOFT_SHADOW } from '@/brand';

import type { CoordinateMapProps } from './CoordinateMap';

/**
 * Leaflet + OpenStreetMap 구현(Ask First 1 결정). CoordinateMap 이 React.lazy 로 불러옵니다.
 * 지도 라이브러리를 바꾸면 이 파일과 package.json 의존성만 바뀝니다.
 * 좌표는 주소 검색(카카오) 결과 WGS84 를 그대로 씁니다.
 */
const SEOUL_CITY_HALL: [number, number] = [37.5665, 126.978];
const DEFAULT_ZOOM = 11;
const MARKER_ZOOM = 17;
const OSM_ATTRIBUTION =
  '© <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noreferrer">OpenStreetMap</a> contributors';

// 기본 마커 이미지(번들 경로 문제)를 피하려고 BRAND 색 점 마커를 씁니다.
const markerIcon = L.divIcon({
  className: '',
  html: `<div style="width:22px;height:22px;border-radius:50%;background:${BRAND.primary};border:3px solid ${BRAND.surface};box-shadow:${SOFT_SHADOW};"></div>`,
  iconSize: [22, 22],
  iconAnchor: [11, 11],
});

function round(value: number) {
  return Math.round(value * 1e7) / 1e7;
}

function isValid(lat: number | null | undefined, lng: number | null | undefined): boolean {
  return (
    typeof lat === 'number' &&
    typeof lng === 'number' &&
    Number.isFinite(lat) &&
    Number.isFinite(lng)
  );
}

function ClickToPlace({ onChange }: { onChange: (lat: number, lng: number) => void }) {
  useMapEvents({
    click: (event) => onChange(round(event.latlng.lat), round(event.latlng.lng)),
  });
  return null;
}

/** 바깥(입력칸·주소 검색)에서 좌표가 바뀌면 필요할 때만 마커 쪽으로 옮깁니다(드래그 중 화면이 튀지 않게). */
function FollowPosition({ position }: { position: [number, number] | null }) {
  const map = useMap();
  useEffect(() => {
    if (!position) return;
    const bounds = map.getBounds().pad(-0.15);
    // 처음(서울 전체 보기)이거나 마커가 화면 밖이면 마커 쪽으로 확대·이동
    if (map.getZoom() < 15 || !bounds.contains(position))
      map.setView(position, Math.max(map.getZoom(), 16));
  }, [map, position]);
  return null;
}

export default function CoordinateMapView({
  latitude,
  longitude,
  onChange,
  readOnly = false,
  height = 320,
}: CoordinateMapProps) {
  const position = useMemo<[number, number] | null>(
    () => (isValid(latitude, longitude) ? [latitude as number, longitude as number] : null),
    [latitude, longitude],
  );
  const editable = !readOnly && Boolean(onChange);

  return (
    <div
      style={{ height, borderRadius: 12, overflow: 'hidden', border: `1px solid ${BRAND.border}` }}
    >
      <MapContainer
        center={position ?? SEOUL_CITY_HALL}
        zoom={position ? MARKER_ZOOM : DEFAULT_ZOOM}
        style={{ height: '100%', width: '100%' }}
        scrollWheelZoom={editable}
      >
        <TileLayer
          url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
          attribution={OSM_ATTRIBUTION}
          maxZoom={19}
        />
        {position && (
          <Marker
            position={position}
            icon={markerIcon}
            draggable={editable}
            eventHandlers={
              editable
                ? {
                    dragend: (event) => {
                      const next = (event.target as L.Marker).getLatLng();
                      onChange?.(round(next.lat), round(next.lng));
                    },
                  }
                : undefined
            }
          />
        )}
        {editable && onChange && <ClickToPlace onChange={onChange} />}
        <FollowPosition position={position} />
      </MapContainer>
    </div>
  );
}
