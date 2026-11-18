import { Button, Flex, Skeleton, Typography } from 'antd';
import { useEffect, useMemo, useRef, useState } from 'react';

import { BRAND } from '@/brand';

import { CoordinateMap, type CoordinateMapProps } from './CoordinateMap';
import { addKakaoZoomControl, kakaoBoundsBox } from './kakao/kakaoMapExtras';
import type { KakaoMap, KakaoMarker, KakaoMouseEvent, KakaoNamespace } from './kakao/kakaoTypes';
import { useKakaoMaps } from './kakao/useKakaoMaps';
import {
  coordinatePositionOf,
  followCoordinateView,
  initialCoordinateView,
  isComfortablyVisible,
  isCoordinateEditable,
  pickedCoordinate,
} from './kakaoCoordinateView';

/**
 * 아파트 좌표 지도(카카오). props 는 Leaflet CoordinateMap 과 같습니다(latitude·longitude·onChange·readOnly·height).
 * 편집 모드: 지도 클릭으로 그 자리에 마커 놓기(마커가 있어도 옮김)·마커 드래그 → onChange(소수 7자리). 읽기 전용: 마커만.
 * SDK 는 공용 로더(useKakaoMaps·VITE_KAKAO_MAP_APP_KEY)를 쓰고, 키가 없거나 로드에 실패하면 기존 Leaflet
 * CoordinateMap 을 그대로 보여 줍니다(실패면 "다시 불러오기" 링크를 더 둠). 카카오 로고·저작권 표기는 SDK 가 그리는 그대로 둡니다.
 */

const TEXTS = {
  hint: '지도를 누르면 그 자리에 마커를 놓고, 마커를 끌어 옮길 수 있어요. 위도·경도 칸과 서로 맞춰져요.',
  retry: '카카오 지도 다시 불러오기',
} as const;

// Leaflet 점 마커와 같은 모양(BRAND 초록 22px 점 + 흰 테두리 3px + 옅은 그림자). 이미지 가운데가 좌표
const MARKER_SIZE = 30;
const MARKER_SVG = `<svg xmlns="http://www.w3.org/2000/svg" width="${MARKER_SIZE}" height="${MARKER_SIZE}" viewBox="0 0 30 30"><defs><filter id="s" x="-50%" y="-50%" width="200%" height="200%"><feDropShadow dx="0" dy="1.5" stdDeviation="1.5" flood-color="#10271E" flood-opacity="0.25"/></filter></defs><circle cx="15" cy="15" r="9.5" fill="${BRAND.primary}" stroke="${BRAND.surface}" stroke-width="3" filter="url(#s)"/></svg>`;
const MARKER_IMAGE_URL = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(MARKER_SVG)}`;

export function KakaoCoordinateMap(props: CoordinateMapProps) {
  const kakaoState = useKakaoMaps();
  const height = props.height ?? 320;

  if (kakaoState.status === 'ready')
    return <KakaoCoordinateMapView {...props} kakao={kakaoState.kakao} height={height} />;
  if (kakaoState.status === 'loading')
    return <Skeleton.Node active style={{ width: '100%', height }} />;

  // 키 없음·로드 실패: 기존 Leaflet 지도(편집 힌트 포함)를 그대로
  return (
    <Flex vertical gap={6}>
      <CoordinateMap {...props} />
      {kakaoState.status === 'failed' && (
        <Button
          size="small"
          type="link"
          onClick={kakaoState.retry}
          style={{ padding: 0, alignSelf: 'flex-start' }}
        >
          {TEXTS.retry}
        </Button>
      )}
    </Flex>
  );
}

function KakaoCoordinateMapView({
  kakao,
  latitude,
  longitude,
  onChange,
  readOnly = false,
  height,
}: CoordinateMapProps & { kakao: KakaoNamespace; height: number }) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<KakaoMap | null>(null);
  const markerRef = useRef<{ marker: KakaoMarker; onDragEnd: () => void } | null>(null);
  const [map, setMap] = useState<KakaoMap | null>(null);

  const position = useMemo(() => coordinatePositionOf(latitude, longitude), [latitude, longitude]);
  const editable = isCoordinateEditable(readOnly, onChange);

  // 리스너는 한 번만 붙이고 최신 값은 ref 로 읽습니다.
  const latest = useRef({ onChange, editable, position });
  useEffect(() => {
    latest.current = { onChange, editable, position };
  });

  // 지도 만들기(StrictMode 재실행에도 같은 지도) + 확대·축소 버튼 + 지도 클릭 → 좌표 + 크기 변화 → relayout
  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;
    const { maps } = kakao;
    if (!mapRef.current) {
      const view = initialCoordinateView(latest.current.position);
      const created = new maps.Map(container, {
        center: new maps.LatLng(view.center.latitude, view.center.longitude),
        level: view.level,
      });
      addKakaoZoomControl(maps, created);
      mapRef.current = created;
    }
    const current = mapRef.current;
    setMap(current);

    const onClick = (event: KakaoMouseEvent) => {
      const state = latest.current;
      const next = pickedCoordinate(event.latLng.getLat(), event.latLng.getLng(), state.editable);
      if (next) state.onChange?.(next.latitude, next.longitude);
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

  // 휠 확대는 편집 모드에서만(Leaflet scrollWheelZoom 과 같게). 확대·축소 버튼은 늘 씀
  useEffect(() => {
    map?.setZoomable(editable);
  }, [map, editable]);

  // 마커: 좌표를 따라감. 편집 모드면 드래그 가능
  useEffect(() => {
    if (!map) return;
    const { maps } = kakao;
    if (!position) {
      if (markerRef.current) {
        maps.event.removeListener(markerRef.current.marker, 'dragend', markerRef.current.onDragEnd);
        markerRef.current.marker.setMap(null);
        markerRef.current = null;
      }
      return;
    }
    const latLng = new maps.LatLng(position.latitude, position.longitude);
    if (!markerRef.current) {
      const marker = new maps.Marker({
        position: latLng,
        map,
        image: new maps.MarkerImage(MARKER_IMAGE_URL, new maps.Size(MARKER_SIZE, MARKER_SIZE), {
          offset: new maps.Point(MARKER_SIZE / 2, MARKER_SIZE / 2),
        }),
        draggable: editable,
        // 마커를 눌러도 지도 클릭(좌표 이동)이 일어나지 않게
        clickable: true,
        zIndex: 10,
      });
      const onDragEnd = () => {
        const state = latest.current;
        const next = marker.getPosition();
        const picked = pickedCoordinate(next.getLat(), next.getLng(), state.editable);
        if (picked) state.onChange?.(picked.latitude, picked.longitude);
      };
      maps.event.addListener(marker, 'dragend', onDragEnd);
      markerRef.current = { marker, onDragEnd };
    } else {
      markerRef.current.marker.setPosition(latLng);
      markerRef.current.marker.setDraggable(editable);
    }
  }, [kakao, map, position, editable]);

  // 바깥(입력칸·주소 검색)에서 좌표가 바뀌면 필요할 때만 마커 쪽으로 옮깁니다(드래그·클릭 직후 화면이 튀지 않게).
  useEffect(() => {
    if (!map || !position) return;
    const { maps } = kakao;
    const latLng = new maps.LatLng(position.latitude, position.longitude);
    const viewBounds = map.getBounds();
    const box = kakaoBoundsBox(viewBounds);
    const visible = box ? isComfortablyVisible(box, position) : viewBounds.contain(latLng);
    const next = followCoordinateView({ position, level: map.getLevel(), visible });
    if (!next) return;
    map.setLevel(next.level);
    map.setCenter(new maps.LatLng(next.center.latitude, next.center.longitude));
  }, [kakao, map, position]);

  // 언마운트: 마커 정리
  useEffect(
    () => () => {
      if (!markerRef.current) return;
      kakao.maps.event.removeListener(
        markerRef.current.marker,
        'dragend',
        markerRef.current.onDragEnd,
      );
      markerRef.current.marker.setMap(null);
      markerRef.current = null;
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
      {!readOnly && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>{TEXTS.hint}</Typography.Text>
      )}
    </Flex>
  );
}
