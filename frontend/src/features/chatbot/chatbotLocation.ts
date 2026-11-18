/**
 * 챗봇 "내 위치 기준" 질문에 같이 보내는 현재 위치(FE-001).
 *
 * 사용자가 위치 버튼을 눌렀을 때만 한 번 측정하고, 계속 추적하지 않는다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

/** 서버로 보내는 위치. 근거 계약 v2 요청 `location`(BE-002와 합의 예정) 모양을 따른다. */
export interface ChatbotLocation {
  latitude: number;
  longitude: number;
  /** 측정 오차 반경(m). */
  accuracy: number;
  /** 측정 시각(ISO 8601). */
  capturedAt: string;
}

/** 이보다 오차가 크면 "주변" 답변에 쓰기 어려워 다시 측정하게 한다. */
export const MAX_ACCURACY_METERS = 100;
/** 이보다 오래된 위치는 만료로 보고, 보내기 전에 다시 측정한다. */
export const MAX_LOCATION_AGE_MS = 2 * 60 * 1000;

/** expo-location 측정 결과에서 필요한 값만 받는다(값이 빠질 수 있다). */
export interface RawLocationFix {
  latitude?: number | null;
  longitude?: number | null;
  accuracy?: number | null;
  /** 측정 시각(epoch ms). */
  timestamp?: number | null;
}

export type LocationFixCheck =
  | { ok: true; location: ChatbotLocation }
  | { ok: false; reason: 'incomplete' | 'inaccurate' | 'stale' };

function isFiniteNumber(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

/** 1m 안팎(소수 5자리)까지만 보낸다. 그보다 정밀한 좌표는 답변에 필요 없다. */
function roundCoordinate(value: number): number {
  return Math.round(value * 1e5) / 1e5;
}

/**
 * 측정 결과를 보낼 수 있는 위치인지 판단한다.
 * - 좌표가 하나라도 없거나 범위를 벗어나면 incomplete
 * - 오차를 모르거나 MAX_ACCURACY_METERS 보다 크면 inaccurate
 * - 측정 시각이 없거나 MAX_LOCATION_AGE_MS 보다 오래됐으면 stale
 */
export function evaluateLocationFix(fix: RawLocationFix, nowMs: number): LocationFixCheck {
  const { latitude, longitude, accuracy, timestamp } = fix;
  if (
    !isFiniteNumber(latitude) ||
    !isFiniteNumber(longitude) ||
    Math.abs(latitude) > 90 ||
    Math.abs(longitude) > 180
  ) {
    return { ok: false, reason: 'incomplete' };
  }
  if (!isFiniteNumber(accuracy) || accuracy < 0 || accuracy > MAX_ACCURACY_METERS) {
    return { ok: false, reason: 'inaccurate' };
  }
  if (!isFiniteNumber(timestamp) || nowMs - timestamp > MAX_LOCATION_AGE_MS) {
    return { ok: false, reason: 'stale' };
  }

  return {
    ok: true,
    location: {
      latitude: roundCoordinate(latitude),
      longitude: roundCoordinate(longitude),
      accuracy: Math.round(accuracy),
      capturedAt: new Date(timestamp).toISOString(),
    },
  };
}

/** 이미 받아 둔 위치가 보내기 시점에 만료됐는지. */
export function isLocationExpired(location: ChatbotLocation, nowMs: number): boolean {
  const capturedAtMs = Date.parse(location.capturedAt);
  return !Number.isFinite(capturedAtMs) || nowMs - capturedAtMs > MAX_LOCATION_AGE_MS;
}

/** 기준 표시 문구. 단지 중심을 현재 위치처럼 보이게 하지 않는다. */
export function locationBasisLabel(location: ChatbotLocation | null): string {
  return location === null ? '단지 중심 기준' : `내 위치 기준 · 약 ${location.accuracy}m`;
}
