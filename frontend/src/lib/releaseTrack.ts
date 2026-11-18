/**
 * Google Play 단계별 출시(PLAY-CORE-001)용 빌드 트랙입니다.
 *
 * - core: GPS 없는 선행 버전. 로그인 → 단지 검색 → 상세·실거래 → 관심 단지 저장만 제공합니다.
 *   위치·임장·사진/음성·AI·채팅·커뮤니티·스터디·푸시 알림은 진입점과 라우트를 모두 막습니다.
 * - gps: 전체 기능(기존 동작). 값이 없으면 이 트랙으로 봅니다.
 *
 * EXPO_PUBLIC_ 값은 빌드 시 번들에 인라인되므로 반드시 정적 접근으로 읽습니다.
 * 범위 기준: docs/PLAY_CORE_SCOPE_DRAFT.md
 */
export type ReleaseTrack = 'core' | 'gps';

export function parseReleaseTrack(value: string | undefined): ReleaseTrack {
  return value?.trim().toLowerCase() === 'core' ? 'core' : 'gps';
}

export const releaseTrack: ReleaseTrack = parseReleaseTrack(process.env.EXPO_PUBLIC_RELEASE_TRACK);

export const isCoreTrack = releaseTrack === 'core';

/** 로그인 직후·화면 이탈 시 돌아가는 첫 화면. core는 홈 탭이 없어 지도가 첫 화면입니다. */
export const APP_HOME_ROUTE = isCoreTrack ? '/(app)/(tabs)/map' : '/(app)/(tabs)/home';

/**
 * core에서 열 수 없는 경로의 첫 세그먼트입니다. usePathname() 값에는 (app)·(tabs) 같은
 * 그룹 세그먼트가 빠지므로 '/study/3', '/home' 형태로 비교합니다.
 */
const CORE_BLOCKED_SEGMENTS = new Set([
  'listing',
  'partner-inquiry',
  'partner-inquiries',
  'ads-preview',
  'home',
  'community',
  'member',
  'message',
  'chat',
  'post',
  'study',
  'field',
  'field-summary',
  'field-visit-waiting',
  'report',
  'report-generating',
  'report-publication',
  'blocked-members',
  'sanctions',
  'residence-verification',
  'open',
  'chatbot',
  'onboarding',
]);

export function isPathBlockedInCore(pathname: string): boolean {
  const firstSegment = pathname.split('/').find((segment) => segment && !segment.startsWith('('));
  return firstSegment !== undefined && CORE_BLOCKED_SEGMENTS.has(firstSegment);
}
