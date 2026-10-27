import type { ReleaseTrack } from './releaseTrack';

/**
 * 위치 권한 요청 전 앱 안내 문구입니다 (FE-015).
 *
 * gps 는 임장 중 위치 포그라운드 서비스로 이동 경로를 기기에 기록하므로(서버 전송 없음)
 * 그 사실을 알려야 합니다. core 는 임장 궤적 수집이 없어 지도·임장 시작 확인 목적만 씁니다.
 * 동작 근거: docs/GPS_LOCATION_DECLARATION.md
 */
const LOCATION_PURPOSE =
  '주변 아파트를 지도에 표시하고, 임장 시작 시 대상 아파트 근처인지 확인하기 위해 위치';

export function locationPermissionMessage(track: ReleaseTrack): string {
  if (track === 'core') {
    return `${LOCATION_PURPOSE} 정보를 사용해요.`;
  }
  return `${LOCATION_PURPOSE}를 사용해요. 임장 중에는 '임장 기록 중' 알림이 떠 있는 동안 이동 경로를 기록해 요약 이미지를 만들고, 경로는 서버로 보내지 않아요.`;
}
