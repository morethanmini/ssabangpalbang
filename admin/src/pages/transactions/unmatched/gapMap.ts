import type { GapRecommendationGeocode } from '@/api/transactionGaps';
import {
  groupMapPoints,
  isValidPosition,
  type MapMarker,
  type MapPoint,
  type MapPosition,
} from '@/pages/transactions/transactionMap';

import { MAP_COPY, distanceTag } from './copy';
import type { CandidateEntry } from './groupSummary';
import { CANDIDATE_ORIGIN_LABELS } from './labels';

/** 거리 추천이 아닌 행(검색으로 고름·방금 등록)의 상세 값(단지 상세 조회 결과) */
export interface PickedDetail extends MapPosition {
  name: string | null;
}

/**
 * 미매칭 작업 화면 지도 마커(순수 함수).
 * - 실거래 대표 위치: 추천 응답 geocode 좌표(라벨 "실거래 위치")
 * - 거리 추천 행: 응답 candidates 좌표(표 순서 번호 + 단지명, 둘째 줄 거리)
 * - 검색으로 고름·방금 등록 행: 단지 상세에 좌표가 있을 때만(둘째 줄 출처)
 * 좌표가 같은 단지는 마커 하나로 묶고(이름 " · "), targetId 단지가 들어 있는 마커를 강조합니다.
 * 순서 번호는 표의 "순서" 열(entries 순서 + 1)과 같습니다.
 */
export function gapMapMarkers(input: {
  geocode: Pick<GapRecommendationGeocode, 'latitude' | 'longitude'> | null | undefined;
  entries: readonly CandidateEntry[];
  /** apartmentId → 상세(좌표·이름). 없거나 좌표가 없으면 그 행은 마커 없음 */
  pickedDetail: (apartmentId: number) => PickedDetail | null | undefined;
  targetId: number | null;
}): MapMarker[] {
  const points: MapPoint[] = [];
  const { geocode } = input;
  if (geocode && isValidPosition(geocode.latitude, geocode.longitude)) {
    points.push({
      key: 'origin',
      kind: 'origin',
      latitude: geocode.latitude,
      longitude: geocode.longitude,
      order: null,
      name: MAP_COPY.origin,
      caption: null,
      apartmentId: null,
    });
  }
  input.entries.forEach((entry, index) => {
    const order = index + 1;
    if (entry.geo) {
      points.push({
        key: `apt-${entry.apartmentId}`,
        kind: 'candidate',
        latitude: entry.geo.latitude,
        longitude: entry.geo.longitude,
        order,
        name: entry.geo.name,
        caption: distanceTag(entry.geo.distanceMeters),
        apartmentId: entry.apartmentId,
      });
      return;
    }
    const detail = input.pickedDetail(entry.apartmentId);
    if (!detail || !isValidPosition(detail.latitude, detail.longitude)) return;
    const origin = entry.origins.find((item) => item !== 'GEO');
    points.push({
      key: `apt-${entry.apartmentId}`,
      kind: 'picked',
      latitude: detail.latitude,
      longitude: detail.longitude,
      order,
      name: detail.name?.trim() || `#${entry.apartmentId}`,
      caption: origin ? CANDIDATE_ORIGIN_LABELS[origin] : null,
      apartmentId: entry.apartmentId,
    });
  });
  return groupMapPoints(points, input.targetId);
}
