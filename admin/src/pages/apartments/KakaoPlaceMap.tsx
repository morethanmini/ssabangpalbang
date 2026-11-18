import { Flex, Typography } from 'antd';
import { useEffect, useRef, useState } from 'react';

import { BRAND } from '@/brand';
import type {
  KakaoMap,
  KakaoMarker,
  KakaoMouseEvent,
  KakaoNamespace,
  KakaoPlace,
} from '@/components/apartment/kakao/kakaoTypes';

import { PLACE_SEARCH_COPY } from './copy';
import type { ArrangedPlace } from './placeSearch';

/**
 * 등록 화면 카카오 지도. 검색 결과 마커(누르면 선택), 선택 핀(BRAND 색, 드래그로 좌표 수정, 핀이 없을 때만 지도 클릭으로 놓기).
 * 핀 좌표는 폼 latitude·longitude 를 따라가고, 바뀐 좌표가 화면 밖일 때만 지도를 옮깁니다.
 * 카카오 로고·저작권 표기는 SDK 가 그리는 그대로 두고 덮는 요소를 두지 않습니다.
 */
const SEOUL_CITY_HALL = { latitude: 37.5665, longitude: 126.978 };
const DEFAULT_LEVEL = 8;
const SELECTED_LEVEL = 3;
const PIN_SIZE = { width: 34, height: 44 };

const PIN_SVG = `<svg xmlns="http://www.w3.org/2000/svg" width="34" height="44" viewBox="0 0 34 44"><path d="M17 1.5C8.4 1.5 1.5 8.3 1.5 16.8 1.5 28.4 17 42.5 17 42.5s15.5-14.1 15.5-25.7C32.5 8.3 25.6 1.5 17 1.5z" fill="${BRAND.primary}" stroke="${BRAND.surface}" stroke-width="2"/><circle cx="17" cy="17" r="6" fill="${BRAND.surface}"/></svg>`;
const PIN_IMAGE_URL = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(PIN_SVG)}`;

function round7(value: number) {
  return Math.round(value * 1e7) / 1e7;
}

function isValid(lat: number | null | undefined, lng: number | null | undefined) {
  return (
    typeof lat === 'number' &&
    typeof lng === 'number' &&
    Number.isFinite(lat) &&
    Number.isFinite(lng)
  );
}

function placePosition(place: KakaoPlace): { latitude: number; longitude: number } | null {
  const latitude = Number(place.y);
  const longitude = Number(place.x);
  if (!place.x || !place.y || !Number.isFinite(latitude) || !Number.isFinite(longitude))
    return null;
  return { latitude, longitude };
}

export interface KakaoPlaceMapProps {
  kakao: KakaoNamespace;
  places: ArrangedPlace[];
  selectedPlaceId: string | null;
  /** 같은 결과를 다시 눌러도 지도를 그 장소로 옮기도록 선택할 때마다 바뀌는 값 */
  focusSeq?: number;
  latitude: number | null | undefined;
  longitude: number | null | undefined;
  onPinMove?: (latitude: number, longitude: number) => void;
  onPlaceClick?: (place: KakaoPlace) => void;
  readOnly?: boolean;
  height?: number;
}

export function KakaoPlaceMap({
  kakao,
  places,
  selectedPlaceId,
  focusSeq,
  latitude,
  longitude,
  onPinMove,
  onPlaceClick,
  readOnly = false,
  height = 400,
}: KakaoPlaceMapProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<KakaoMap | null>(null);
  const pinRef = useRef<{ marker: KakaoMarker; onDragEnd: () => void } | null>(null);
  const [map, setMap] = useState<KakaoMap | null>(null);
  const hasPin = isValid(latitude, longitude);

  // 리스너는 한 번만 붙이고 최신 값은 ref 로 읽습니다.
  const latest = useRef({ onPinMove, onPlaceClick, readOnly, hasPin, places });
  useEffect(() => {
    latest.current = { onPinMove, onPlaceClick, readOnly, hasPin, places };
  });

  // 지도 만들기(StrictMode 재실행에도 같은 지도를 씀) + 빈 곳 클릭 → 핀 놓기 + 크기 변화 → relayout
  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    const { maps } = kakao;
    if (!mapRef.current) {
      mapRef.current = new maps.Map(container, {
        center: new maps.LatLng(SEOUL_CITY_HALL.latitude, SEOUL_CITY_HALL.longitude),
        level: DEFAULT_LEVEL,
      });
    }
    const current = mapRef.current;
    setMap(current);

    const onClick = (event: KakaoMouseEvent) => {
      const state = latest.current;
      if (state.readOnly || state.hasPin || !state.onPinMove) return;
      state.onPinMove(round7(event.latLng.getLat()), round7(event.latLng.getLng()));
    };
    maps.event.addListener(current, 'click', onClick);

    const observer = new ResizeObserver(() => current.relayout());
    observer.observe(container);
    current.relayout();

    return () => {
      maps.event.removeListener(current, 'click', onClick);
      observer.disconnect();
    };
  }, [kakao]);

  // 결과 마커: 결과가 바뀌면 다시 그리고 선택 가능한 결과가 모두 보이게
  useEffect(() => {
    if (!map) return;
    const { maps } = kakao;
    const bounds = new maps.LatLngBounds();
    let boundsCount = 0;
    const created: { marker: KakaoMarker; onClick: (() => void) | null }[] = [];

    for (const item of places) {
      const position = placePosition(item.place);
      if (!position) continue;
      const latLng = new maps.LatLng(position.latitude, position.longitude);
      const marker = new maps.Marker({
        position: latLng,
        map,
        title: item.place.place_name,
        clickable: item.selectable,
        zIndex: 1,
        opacity: item.selectable ? 1 : 0.4,
      });
      let onClick: (() => void) | null = null;
      if (item.selectable) {
        onClick = () => {
          const state = latest.current;
          if (!state.readOnly) state.onPlaceClick?.(item.place);
        };
        maps.event.addListener(marker, 'click', onClick);
        bounds.extend(latLng);
        boundsCount += 1;
      }
      created.push({ marker, onClick });
    }
    if (boundsCount > 0) map.setBounds(bounds);

    return () => {
      for (const { marker, onClick } of created) {
        if (onClick) maps.event.removeListener(marker, 'click', onClick);
        marker.setMap(null);
      }
    };
  }, [kakao, map, places]);

  // 선택한 장소로 이동·확대
  useEffect(() => {
    if (!map || !selectedPlaceId) return;
    const item = latest.current.places.find((candidate) => candidate.place.id === selectedPlaceId);
    const position = item ? placePosition(item.place) : null;
    if (!position) return;
    map.setLevel(SELECTED_LEVEL);
    map.panTo(new kakao.maps.LatLng(position.latitude, position.longitude));
  }, [kakao, map, selectedPlaceId, focusSeq]);

  // 선택 핀: 폼 좌표를 따라감
  useEffect(() => {
    if (!map) return;
    const { maps } = kakao;
    if (!isValid(latitude, longitude)) {
      if (pinRef.current) {
        maps.event.removeListener(pinRef.current.marker, 'dragend', pinRef.current.onDragEnd);
        pinRef.current.marker.setMap(null);
        pinRef.current = null;
      }
      return;
    }
    const position = new maps.LatLng(latitude as number, longitude as number);
    if (!pinRef.current) {
      const marker = new maps.Marker({
        position,
        map,
        image: new maps.MarkerImage(PIN_IMAGE_URL, new maps.Size(PIN_SIZE.width, PIN_SIZE.height), {
          offset: new maps.Point(PIN_SIZE.width / 2, PIN_SIZE.height),
        }),
        draggable: !readOnly,
        zIndex: 10,
      });
      const onDragEnd = () => {
        const next = marker.getPosition();
        latest.current.onPinMove?.(round7(next.getLat()), round7(next.getLng()));
      };
      maps.event.addListener(marker, 'dragend', onDragEnd);
      pinRef.current = { marker, onDragEnd };
    } else {
      pinRef.current.marker.setPosition(position);
      pinRef.current.marker.setDraggable(!readOnly);
    }
    if (!map.getBounds().contain(position)) map.panTo(position);
  }, [kakao, map, latitude, longitude, readOnly]);

  // 언마운트: 핀 정리
  useEffect(
    () => () => {
      if (!pinRef.current) return;
      kakao.maps.event.removeListener(pinRef.current.marker, 'dragend', pinRef.current.onDragEnd);
      pinRef.current.marker.setMap(null);
      pinRef.current = null;
    },
    [kakao],
  );

  return (
    <Flex vertical gap={6}>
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
      {hasPin && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.label }}>
          위도 {latitude} · 경도 {longitude}
        </Typography.Text>
      )}
      {!readOnly && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          {PLACE_SEARCH_COPY.pinHint}
        </Typography.Text>
      )}
    </Flex>
  );
}
