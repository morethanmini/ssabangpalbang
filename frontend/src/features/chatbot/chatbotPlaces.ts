/**
 * 챗봇 장소 질문 답변(BE-002)의 장소 카드에 보일 내용을 고릅니다.
 * 화면 코드와 떼어 `chatbotPlaces.test.mjs`로 시험합니다. 다른 모듈을 import 하지 않습니다.
 */

export interface PlaceCardInput {
  placeId?: unknown;
  name?: unknown;
  category?: unknown;
  address?: unknown;
  distanceMeters?: unknown;
  placeUrl?: unknown;
  /** 도보 경로 상태(BE-003). OK일 때만 도보 거리·분이 있다. */
  walkingStatus?: unknown;
  walkingDistanceMeters?: unknown;
  walkingMinutes?: unknown;
}

export interface PlaceSearchInput {
  status?: unknown;
  reason?: unknown;
  facilityLabel?: unknown;
  locationBasis?: unknown;
  radiusMeters?: unknown;
  /** 내 위치 기준이면 100(거리를 100m 단위로 반올림). 있으면 "약"을 붙인다. */
  distanceRoundingMeters?: unknown;
  notice?: unknown;
  places?: unknown;
}

export interface DisplayPlace {
  placeId: string;
  name: string;
  category: string | null;
  address: string | null;
  distanceLabel: string;
  /** 도보 경로 표시. 예: "도보 약 4분 · 경로 320m", "도보 시간 조회 불가". 조회 대상이 아니면 null. */
  walkingLabel: string | null;
  /** 카카오맵 장소 페이지만. 없으면 null(누를 수 없음). */
  mapUrl: string | null;
}

export interface DisplayPlaceSearch {
  /** 카드 머리말. 예: "단지 중심 기준 편의점 · 카카오맵 검색" */
  title: string;
  /** 결과 없음·외부 실패 안내. 결과가 있으면 null. */
  message: string | null;
  notice: string | null;
  /** 내 위치 기준이라 도보 시간을 제공하지 않을 때의 안내. 아니면 null. */
  walkingNote: string | null;
  places: DisplayPlace[];
  /** 접어 둔 장소 수(처음에는 MAX_VISIBLE_PLACES까지만 보여 줌). */
  hiddenCount: number;
}

export const MAX_VISIBLE_PLACES = 5;

const KAKAO_PLACE_URL = /^https:\/\/place\.map\.kakao\.com\/[A-Za-z0-9/_-]*$/;

/** 카카오맵 장소 페이지(https)만 엽니다. 그 밖의 주소는 열지 않습니다. */
export function kakaoMapUrlOrNull(value: unknown): string | null {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  return KAKAO_PLACE_URL.test(trimmed) ? trimmed : null;
}

/**
 * 기준점에서의 직선거리. 도보 거리로 오해하지 않게 "직선"을 붙입니다.
 * 내 위치 기준(서버가 100m 단위로 반올림)이면 "약"을 붙이고, 0m는 "100m 이내"로 씁니다.
 */
export function formatStraightDistance(value: unknown, approximate = false): string {
  if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) return '';
  const prefix = approximate ? '직선 약 ' : '직선 ';
  if (approximate && value < 100) return '직선 100m 이내';
  if (value < 1000) return `${prefix}${Math.round(value)}m`;
  return `${prefix}${(value / 1000).toFixed(1)}km`;
}

function formatMeters(value: number): string {
  return value < 1000 ? `${Math.round(value)}m` : `${(value / 1000).toFixed(1)}km`;
}

export const WALKING_NOT_PROVIDED_NOTE = '내 위치 기준 답변은 도보 시간을 제공하지 않아요(단지 중심 기준에서 제공).';

/**
 * 도보 경로 표시. 직선거리와 섞지 않고 서버의 도보 값(카카오 보행 경로)만 씁니다.
 * 경로를 못 구했으면 "조회 불가"로 두고 직선거리로 시간을 추정하지 않습니다.
 */
export function formatWalking(place: PlaceCardInput): string | null {
  switch (place.walkingStatus) {
    case 'OK': {
      const minutes = place.walkingMinutes;
      const meters = place.walkingDistanceMeters;
      if (typeof minutes !== 'number' || !Number.isFinite(minutes) || minutes < 0) {
        return '도보 시간 조회 불가';
      }
      const route =
        typeof meters === 'number' && Number.isFinite(meters) && meters >= 0 ? ` · 경로 ${formatMeters(meters)}` : '';
      // 서버 walkingMinutes(초 올림)를 그대로 쓴다. 0분은 출발·도착이 거의 같은 경우뿐이다.
      const rounded = Math.round(minutes);
      return rounded === 0 ? `도보 1분 미만${route}` : `도보 약 ${rounded}분${route}`;
    }
    case 'NO_ROUTE':
      return '도보 경로를 찾지 못했어요';
    case 'QUOTA_EXCEEDED':
    case 'ROUTE_UNAVAILABLE':
      return '도보 시간 조회 불가';
    default:
      // NOT_PROVIDED·NOT_REQUESTED·예전 결과(null)는 장소마다 표시하지 않는다.
      return null;
  }
}

function text(value: unknown): string | null {
  return typeof value === 'string' && value.trim().length > 0 ? value.trim() : null;
}

function basisLabel(locationBasis: unknown): string {
  return locationBasis === 'CURRENT_LOCATION' ? '내 위치 기준' : '단지 중심 기준';
}

function radiusLabel(radiusMeters: unknown): string {
  if (typeof radiusMeters !== 'number' || !Number.isFinite(radiusMeters) || radiusMeters <= 0) {
    return '주변';
  }
  return radiusMeters >= 1000 ? `${(radiusMeters / 1000).toFixed(radiusMeters % 1000 === 0 ? 0 : 1)}km 안` : `${radiusMeters}m 안`;
}

/**
 * 장소 검색 결과를 카드로 그릴 내용으로 바꿉니다. 장소 질문 답변이 아니면 null입니다.
 * 결과 없음(NO_RESULT)과 외부 실패(UNAVAILABLE)는 서로 다른 문구로 안내합니다.
 */
export function buildPlaceSearchDisplay(search: PlaceSearchInput | null | undefined): DisplayPlaceSearch | null {
  if (!search || typeof search !== 'object') return null;
  const facility = text(search.facilityLabel) ?? '주변 장소';
  const title = `${basisLabel(search.locationBasis)} ${facility} · 카카오맵 검색`;
  const notice = text(search.notice);

  if (search.status === 'NO_RESULT') {
    return {
      title,
      message: `${radiusLabel(search.radiusMeters)} ${facility} 검색 결과가 없어요.`,
      notice,
      walkingNote: null,
      places: [],
      hiddenCount: 0,
    };
  }
  if (search.status !== 'FOUND') {
    return {
      title,
      message: '지금은 주변 장소를 확인하지 못했어요. 잠시 후 다시 질문해 주세요.',
      notice: null,
      walkingNote: null,
      places: [],
      hiddenCount: 0,
    };
  }

  const approximate =
    typeof search.distanceRoundingMeters === 'number' && search.distanceRoundingMeters > 1;
  const seen = new Set<string>();
  const places: DisplayPlace[] = [];
  let walkingNotProvided = false;
  const list = Array.isArray(search.places) ? (search.places as PlaceCardInput[]) : [];
  for (const place of list) {
    if (!place || typeof place !== 'object') continue;
    const placeId = text(place.placeId);
    const name = text(place.name);
    if (placeId === null || name === null || seen.has(placeId)) continue;
    seen.add(placeId);
    if (place.walkingStatus === 'NOT_PROVIDED') walkingNotProvided = true;
    places.push({
      placeId,
      name,
      category: text(place.category),
      address: text(place.address),
      distanceLabel: formatStraightDistance(place.distanceMeters, approximate),
      walkingLabel: formatWalking(place),
      mapUrl: kakaoMapUrlOrNull(place.placeUrl),
    });
  }
  if (places.length === 0) {
    return {
      title,
      message: `${radiusLabel(search.radiusMeters)} ${facility} 검색 결과가 없어요.`,
      notice,
      walkingNote: null,
      places: [],
      hiddenCount: 0,
    };
  }
  return {
    title,
    message: null,
    notice,
    walkingNote: walkingNotProvided ? WALKING_NOT_PROVIDED_NOTE : null,
    places,
    hiddenCount: Math.max(0, places.length - MAX_VISIBLE_PLACES),
  };
}

/** 카카오 분류("가정,생활 > 편의점 > GS25")의 마지막 칸만 보여 줍니다. */
export function shortCategory(category: string | null): string | null {
  if (category === null) return null;
  const parts = category.split('>').map((part) => part.trim()).filter((part) => part.length > 0);
  return parts[parts.length - 1] ?? null;
}
