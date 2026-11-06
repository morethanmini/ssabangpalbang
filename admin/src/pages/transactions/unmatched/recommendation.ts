import {
  describeApiError,
  describeQueryError,
  hasErrorCode,
  isForbiddenError,
} from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import {
  GEOCODING_UNAVAILABLE_CODE,
  type GapRecommendation,
  type GapRecommendationCandidate,
  type GapRecommendationRepresentative,
} from '@/api/transactionGaps';

import {
  RECOMMEND_COPY,
  buildYearDiffTag,
  distanceTag,
  dongSeriesTag,
  geocodeFailedCopy,
  hiddenTiedCopy,
  kakaoBuildingNameCopy,
  linkedCountTag,
  noneWithinRadiusCopy,
  representativeAddressCopy,
  unknownRecommendationCopy,
} from './copy';
import type { Tone } from './groupSummary';
import { ADDRESS_KIND_LABELS, labelOf } from './labels';

/**
 * 거리 추천(geo-candidate-recommend) 화면 판단(순수 함수): 근거 태그, 대표 주소 줄, 상태 안내, 자동 지오코딩 여부.
 * 순서·정렬은 서버(rank)를 그대로 쓰고 화면이 다시 계산하지 않습니다. 확률·등급 없이 근거만 보여 줍니다.
 */

/** 준공 차가 이 값 이상이면 주의(warning) 태그 */
export const BUILD_YEAR_WARNING_DIFF = 3;

export type EvidenceKey =
  'distance' | 'tied' | 'dongSeries' | 'buildYear' | 'linked' | 'matcher' | 'removedRule';

export interface EvidenceTag {
  key: EvidenceKey;
  label: string;
  tone: Tone;
}

/**
 * 근거 태그(순서 고정): 거리 → 거리 같음 → 동 번호 앞자리 일치 → 준공 차 → 이 aptSeq 연결 → 매처 후보 → 전에 지운 연결.
 * 동 번호 태그는 단지 번호와 숫자 동이 모두 있을 때만(일치 0건이면 neutral). 연결 0건·매처 아님·지운 규칙 없음은 태그를 만들지 않습니다.
 */
export function evidenceTags(
  candidate: GapRecommendationCandidate,
  representative: Pick<GapRecommendationRepresentative, 'numericDongCount'> | null,
): EvidenceTag[] {
  const tags: EvidenceTag[] = [
    { key: 'distance', label: distanceTag(candidate.distanceMeters), tone: 'info' },
  ];
  if (candidate.distanceTied)
    tags.push({ key: 'tied', label: RECOMMEND_COPY.tied, tone: 'warning' });
  const numericTotal = representative?.numericDongCount ?? 0;
  if (
    candidate.complexNumber !== null &&
    candidate.dongSeriesMatchCount !== null &&
    numericTotal > 0
  ) {
    tags.push({
      key: 'dongSeries',
      label: dongSeriesTag(candidate.complexNumber, candidate.dongSeriesMatchCount, numericTotal),
      tone: candidate.dongSeriesMatchCount > 0 ? 'success' : 'neutral',
    });
  }
  if (candidate.buildYearDiff !== null) {
    tags.push({
      key: 'buildYear',
      label: buildYearDiffTag(candidate.buildYearDiff),
      tone: candidate.buildYearDiff >= BUILD_YEAR_WARNING_DIFF ? 'warning' : 'neutral',
    });
  }
  if (candidate.linkedTransactionCount > 0)
    tags.push({
      key: 'linked',
      label: linkedCountTag(candidate.linkedTransactionCount),
      tone: 'info',
    });
  if (candidate.matcherCandidate)
    tags.push({ key: 'matcher', label: RECOMMEND_COPY.matcherCandidate, tone: 'info' });
  if (candidate.removedRule)
    tags.push({ key: 'removedRule', label: RECOMMEND_COPY.removedRule, tone: 'warning' });
  return tags;
}

/**
 * 추천 표 위 대표 주소 줄. 채택한 종류(addressKind)가 있으면 그 주소, 없으면 지번 → 도로명.
 * 주소가 하나도 없으면 null(원문이 없으면 RECOMMEND_COPY.noRepresentative 를 화면이 씀).
 */
export function representativeText(
  representative: GapRecommendationRepresentative | null,
): string | null {
  if (!representative) return null;
  const jibun = representative.jibunAddress?.trim() || null;
  const road = representative.roadAddress?.trim() || null;
  const kind = representative.addressKind ?? (jibun ? 'JIBUN' : road ? 'ROAD' : null);
  if (!kind) return null;
  const useRoad = kind === 'ROAD' || (kind !== 'JIBUN' && !jibun);
  const address = useRoad ? road : jibun;
  if (!address) return null;
  const count = useRoad ? representative.roadCount : representative.jibunCount;
  return representativeAddressCopy(
    labelOf(ADDRESS_KIND_LABELS, kind),
    address,
    count ?? null,
    representative.addressTotal,
  );
}

/** GEOCODED 이고 카카오 건물명이 있으면 "(참고) 카카오 건물명: …" */
export function buildingNameText(data: GapRecommendation | null): string | null {
  const name = data?.geocode?.buildingName?.trim();
  return name ? kakaoBuildingNameCopy(name) : null;
}

/**
 * 화면이 POST .../geocode 를 자동으로 1회 부를지. 캐시 없음(NOT_GEOCODED) 또는 낡음(stale)일 때만,
 * FAILED 는 자동 재시도하지 않고(다시 시도 버튼), 같은 aptSeq·마운트에서 이미 불렀으면 다시 부르지 않습니다.
 */
export function shouldAutoGeocode(
  data: GapRecommendation | null | undefined,
  alreadyTried: boolean,
): boolean {
  if (alreadyTried || !data) return false;
  if (data.status === 'FAILED') return false;
  return data.status === 'NOT_GEOCODED' || data.stale;
}

export interface RecommendationState {
  data: GapRecommendation | null;
  /** GET 첫 조회 중(데이터 없음) */
  loading: boolean;
  /** POST .../geocode 진행 중 */
  geocoding: boolean;
  /** GET 404 = 추천 API 가 없는 옛 서버(추천 없음으로 두고 나머지 화면은 동작) */
  unsupported: boolean;
  /** GET 실패(404 제외). 데이터가 남아 있으면 그 데이터를 씁니다 */
  loadError: unknown;
  /** 마지막 POST 실패(503 포함). 자동 재시도하지 않습니다 */
  geocodeError: unknown;
}

/** reload = GET 다시, retry = POST(force 없음) 다시 */
export type NoticeAction = 'reload' | 'retry' | null;

export interface RecommendationNotice {
  key: string;
  tone: 'loading' | 'info' | 'warning' | 'error';
  message: string;
  detail: string | null;
  action: NoticeAction;
}

function notice(
  key: string,
  tone: RecommendationNotice['tone'],
  message: string,
  action: NoticeAction = null,
  detail: string | null = null,
): RecommendationNotice {
  return { key, tone, message, detail, action };
}

function isGeocodingUnavailable(error: unknown): boolean {
  return (
    hasErrorCode(error, GEOCODING_UNAVAILABLE_CODE) ||
    (error instanceof ApiError && error.status === 503)
  );
}

/** 추천 표 위 상태 안내 하나(없으면 null = 후보가 있는 정상 상태) */
export function recommendationNotice(state: RecommendationState): RecommendationNotice | null {
  const { data } = state;
  if (state.geocoding) return notice('geocoding', 'loading', RECOMMEND_COPY.geocoding);
  if (state.loading && !data) return notice('loading', 'loading', RECOMMEND_COPY.loading);
  if (state.unsupported) return notice('unsupported', 'info', RECOMMEND_COPY.unsupported);
  if (state.geocodeError) {
    if (isGeocodingUnavailable(state.geocodeError))
      return notice('unavailable', 'error', RECOMMEND_COPY.unavailable, 'retry');
    return notice(
      'geocodeError',
      'error',
      geocodeFailedCopy(null, null),
      'retry',
      describeApiError(state.geocodeError),
    );
  }
  if (!data) {
    if (state.loadError)
      return notice(
        'loadFailed',
        'error',
        RECOMMEND_COPY.loadFailed,
        isForbiddenError(state.loadError) ? null : 'reload',
        describeQueryError(state.loadError),
      );
    return null;
  }
  switch (data.status) {
    case 'GEOCODED':
      if (data.candidates.length > 0) return null;
      if (data.emptyReason === 'NONE_WITHIN_RADIUS')
        return notice(
          'noneWithinRadius',
          'warning',
          noneWithinRadiusCopy(data.maxDistanceMeters, data.nearestDistanceMeters),
        );
      if (data.emptyReason === 'NO_APARTMENT_IN_LEGAL_DONG')
        return notice('noApartment', 'info', RECOMMEND_COPY.noApartmentInLegalDong);
      return notice(
        'emptyUnknown',
        'info',
        unknownRecommendationCopy(data.emptyReason ?? data.status),
      );
    case 'NOT_GEOCODED':
      return notice('notGeocoded', 'info', RECOMMEND_COPY.notGeocoded, 'retry');
    case 'NOT_FOUND':
      return notice('notFound', 'warning', RECOMMEND_COPY.notFound);
    case 'NO_ADDRESS':
      return notice('noAddress', 'info', RECOMMEND_COPY.noAddress);
    case 'SKIPPED_NO_APARTMENT':
      return notice('skipped', 'info', RECOMMEND_COPY.skippedNoApartment);
    case 'FAILED':
      return notice(
        'failed',
        'error',
        geocodeFailedCopy(data.failure?.errorCode ?? null, data.failure?.attemptCount ?? null),
        'retry',
      );
    default:
      return notice('unknown', 'info', unknownRecommendationCopy(data.status));
  }
}

/** 상태 안내와 별개로 붙는 보조 안내(잘린 동률 후보 수, 낡은 캐시) */
export function recommendationNotes(state: RecommendationState): string[] {
  const { data } = state;
  if (!data || state.geocoding || state.unsupported) return [];
  const notes: string[] = [];
  if (data.status === 'GEOCODED' && data.hiddenTiedCount > 0)
    notes.push(hiddenTiedCopy(data.hiddenTiedCount));
  if (data.stale && data.status !== 'FAILED' && !state.geocodeError)
    notes.push(RECOMMEND_COPY.stale);
  return notes;
}

/** "주소로 다시 찾기"(force) 버튼을 보일지: 추천 API 가 있고 응답을 받았을 때 */
export function canForceRefresh(state: RecommendationState): boolean {
  return !state.unsupported && state.data !== null;
}
