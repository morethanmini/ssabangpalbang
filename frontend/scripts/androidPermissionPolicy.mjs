/**
 * Google Play 단계별 출시(FE-017)의 Android 권한 기대값입니다.
 *
 * app.config.ts 의 설정값과 일부러 따로 둡니다. 설정이 아니라 실제 산출물(APK/AAB)의
 * merged manifest 를 이 기준으로 독립 검사하기 위해서입니다.
 * 기준 문서: docs/ANDROID_PERMISSION_CHECK.md
 */

/** 모든 트랙에 반드시 있어야 하는 권한 */
export const REQUIRED_IN_ALL = ['android.permission.INTERNET'];

/** 어떤 트랙에도 있으면 안 되는 권한 */
export const FORBIDDEN_IN_ALL = ['android.permission.ACCESS_BACKGROUND_LOCATION'];

/** core(GPS 없는 선행 버전)에 있으면 안 되는 권한 */
export const FORBIDDEN_IN_CORE = [
  'android.permission.ACCESS_FINE_LOCATION',
  'android.permission.ACCESS_COARSE_LOCATION',
  'android.permission.FOREGROUND_SERVICE',
  'android.permission.FOREGROUND_SERVICE_LOCATION',
  'android.permission.ACTIVITY_RECOGNITION',
  'android.permission.CAMERA',
  'android.permission.RECORD_AUDIO',
  'android.permission.MODIFY_AUDIO_SETTINGS',
  'android.permission.READ_MEDIA_IMAGES',
  'android.permission.READ_MEDIA_VISUAL_USER_SELECTED',
  'android.permission.ACCESS_MEDIA_LOCATION',
  'android.permission.READ_EXTERNAL_STORAGE',
  'android.permission.WRITE_EXTERNAL_STORAGE',
  'android.permission.POST_NOTIFICATIONS',
  'android.permission.RECEIVE_BOOT_COMPLETED',
  'android.permission.SYSTEM_ALERT_WINDOW',
  'com.google.android.c2dm.permission.RECEIVE',
];

/**
 * gps(전체 기능)에서 사용 목적이 확인된 위험(런타임) 권한.
 * 여기 없는 위험 권한이 새로 붙으면 경고합니다(라이브러리 추가로 몰래 붙는 경우 대비).
 */
export const GPS_ALLOWED_DANGEROUS = [
  'android.permission.ACCESS_FINE_LOCATION', // 임장 시작 위치 확인·지도 내 위치
  'android.permission.ACCESS_COARSE_LOCATION',
  'android.permission.CAMERA', // 임장 현장 사진
  'android.permission.RECORD_AUDIO', // 임장 음성 메모
  'android.permission.POST_NOTIFICATIONS', // 스터디·채팅·임장 알림
  'android.permission.READ_MEDIA_IMAGES', // 사진 첨부
  'android.permission.READ_MEDIA_VISUAL_USER_SELECTED',
  'android.permission.READ_EXTERNAL_STORAGE', // Android 12 이하 사진 첨부
  'android.permission.WRITE_EXTERNAL_STORAGE', // Android 9 이하 경로 이미지 저장
  'android.permission.ACTIVITY_RECOGNITION', // Mapbox 위치 보정(라이브러리) — FE-016 에서 필요 여부 확정
];

/** Android 위험(런타임) 권한 중 이 앱 의존성에서 나올 수 있는 것들 */
export const DANGEROUS_PERMISSIONS = new Set([
  ...GPS_ALLOWED_DANGEROUS,
  'android.permission.ACCESS_BACKGROUND_LOCATION',
  'android.permission.ACCESS_MEDIA_LOCATION',
  'android.permission.READ_MEDIA_VIDEO',
  'android.permission.READ_MEDIA_AUDIO',
  'android.permission.READ_CONTACTS',
  'android.permission.READ_PHONE_STATE',
  'android.permission.BLUETOOTH_CONNECT',
  'android.permission.BLUETOOTH_SCAN',
  'android.permission.NEARBY_WIFI_DEVICES',
  'android.permission.BODY_SENSORS',
  'android.permission.READ_CALENDAR',
  'android.permission.WRITE_CALENDAR',
]);

/** 개발(debug) 빌드에서만 붙는 권한. 릴리즈 산출물에서는 금지 그대로 적용합니다. */
export const DEBUG_ONLY_PERMISSIONS = ['android.permission.SYSTEM_ALERT_WINDOW'];

/**
 * @param {{ permissions: string[], foregroundServiceTypes: string[], debuggable?: boolean }} manifest
 * @param {'core' | 'gps'} track
 * @returns {{ errors: string[], warnings: string[] }}
 */
export function evaluateManifest(manifest, track) {
  const permissions = new Set(manifest.permissions);
  const errors = [];
  const warnings = [];

  if (manifest.debuggable) {
    warnings.push('디버그 빌드입니다 — 제출 전 릴리즈(AAB) 산출물로 다시 검사하세요');
  }

  for (const name of REQUIRED_IN_ALL) {
    if (!permissions.has(name)) errors.push(`필수 권한 없음: ${name}`);
  }
  for (const name of FORBIDDEN_IN_ALL) {
    if (permissions.has(name)) errors.push(`금지 권한 포함: ${name}`);
  }
  for (const name of DEBUG_ONLY_PERMISSIONS) {
    if (!permissions.has(name)) continue;
    if (manifest.debuggable) {
      warnings.push(`디버그 빌드 전용 권한(릴리즈에는 없어야 함): ${name}`);
    } else {
      errors.push(`릴리즈 금지 권한 포함: ${name}`);
    }
  }

  if (track === 'core') {
    for (const name of FORBIDDEN_IN_CORE) {
      if (!permissions.has(name) || DEBUG_ONLY_PERMISSIONS.includes(name)) continue;
      errors.push(`core 금지 권한 포함: ${name}`);
    }
    for (const type of manifest.foregroundServiceTypes) {
      if (type === 'location') {
        warnings.push(
          '위치 포그라운드 서비스 선언이 남아 있음(권한은 제거됨) — 라이브러리 기본 선언인지 확인',
        );
      }
    }
  }

  for (const name of permissions) {
    if (!DANGEROUS_PERMISSIONS.has(name)) continue;
    const allowed = track === 'core' ? [] : GPS_ALLOWED_DANGEROUS;
    if (!allowed.includes(name) && !FORBIDDEN_IN_CORE.includes(name)) {
      warnings.push(`사용 목적이 정해지지 않은 위험 권한: ${name}`);
    }
  }

  return { errors, warnings };
}
