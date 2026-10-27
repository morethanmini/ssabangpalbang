import { Flex, Skeleton, Typography } from 'antd';
import { lazy, Suspense } from 'react';

import { BRAND } from '@/brand';

export interface CoordinateMapProps {
  latitude: number | null | undefined;
  longitude: number | null | undefined;
  /** 지도 클릭·마커 드래그로 좌표 지정. readOnly 면 부르지 않음 */
  onChange?: (latitude: number, longitude: number) => void;
  readOnly?: boolean;
  height?: number;
}

const CoordinateMapView = lazy(() => import('./CoordinateMapView'));

/**
 * 좌표 지도(Leaflet + OpenStreetMap). 지도 코드는 처음 열 때만 불러옵니다(React.lazy).
 * 편집 모드: 지도 클릭으로 마커 놓기·마커 드래그. 읽기 전용: 마커만 표시.
 */
export function CoordinateMap(props: CoordinateMapProps) {
  const height = props.height ?? 320;
  return (
    <Flex vertical gap={6}>
      <Suspense fallback={<Skeleton.Node active style={{ width: '100%', height }} />}>
        <CoordinateMapView {...props} height={height} />
      </Suspense>
      {!props.readOnly && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          지도를 누르면 그 자리에 마커를 놓고, 마커를 끌어 옮길 수 있어요. 위도·경도 칸과 서로
          맞춰져요.
        </Typography.Text>
      )}
    </Flex>
  );
}
