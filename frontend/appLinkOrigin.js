/**
 * 공유 링크·Android 앱 링크가 쓰는 웹 도메인의 단일 지점입니다 (FE-018).
 *
 * - 앱 화면의 리포트 공유 주소 (src/features/report/reportShareLink.ts)
 * - gps 빌드의 앱 링크 intentFilters host (app.config.ts)
 * - 설치 앱 확인용 asset_statements (plugins/with-installed-related-apps.js)
 * - 앱 설정의 웹 계정 삭제 주소 (src/lib/support.ts)
 * 가 모두 이 값을 씁니다. 도메인을 바꿀 때는 EXPO_PUBLIC_APP_LINK_ORIGIN 만 바꾸거나
 * 아래 기본값 한 줄만 고칩니다.
 *
 * 서버 쪽(nginx server_name·assetlinks.json, 공유 랜딩 페이지의 og:url·intent 주소)도
 * 같은 도메인이어야 링크가 열립니다 — 앱만 바꾸면 안 됩니다(INF-003).
 *
 * app.config.ts(Node)·config 플러그인(CommonJS)·앱 번들(Metro)이 함께 읽어야 해서
 * TypeScript 가 아니라 CommonJS 로 둡니다. EXPO_PUBLIC_ 값은 앱 번들에 그대로 들어가므로
 * 비밀값을 넣지 않습니다.
 */

/**
 * 기본값. 출시 도메인 ssabangpalbang.kr (2026-10-27 INF-003 결정). API·WebSocket 주소와는 별개입니다.
 * App Link host 는 APK 에 박히므로, 서버에 이 도메인의 HTTPS·assetlinks.json 이 올라간 뒤 gps 빌드를 만듭니다.
 */
const DEFAULT_APP_LINK_ORIGIN = 'https://ssabangpalbang.kr';

/**
 * "https://호스트" 만 허용합니다. 경로·쿼리·끝 슬래시·포트가 붙으면 앱 링크 검증과 공유
 * 주소가 깨지므로 거부합니다. 앱 번들(Hermes)의 URL 구현에 기대지 않으려고 정규식으로 봅니다.
 */
const ORIGIN_PATTERN =
  /^https:\/\/([a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+)$/;

/** 공유·앱 링크 origin 을 정합니다. 값이 없으면 기본값을 씁니다. */
function resolveAppLinkOrigin(rawValue) {
  const value = typeof rawValue === 'string' ? rawValue.trim() : '';
  if (value.length === 0) return DEFAULT_APP_LINK_ORIGIN;

  if (!ORIGIN_PATTERN.test(value)) {
    throw new Error(
      `EXPO_PUBLIC_APP_LINK_ORIGIN must be exactly "https://<host>" (lowercase, no path, port or trailing slash), got "${value}".`,
    );
  }
  return value;
}

/** origin 에서 호스트만 뽑습니다(intentFilters 의 host 값). */
function appLinkHost(origin) {
  const match = ORIGIN_PATTERN.exec(origin);
  if (!match) throw new Error(`Not an https origin: "${origin}".`);
  return match[1];
}

module.exports = { DEFAULT_APP_LINK_ORIGIN, resolveAppLinkOrigin, appLinkHost };
