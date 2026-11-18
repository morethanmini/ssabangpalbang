import { resolveAppLinkOrigin } from '../../../appLinkOrigin.js';

// 도메인은 appLinkOrigin.js 한 곳에서 정합니다(FE-018). EXPO_PUBLIC_ 값은 빌드 때 인라인되므로
// process.env.EXPO_PUBLIC_APP_LINK_ORIGIN 을 그대로 읽어야 합니다(동적 키 금지).
const REPORT_SHARE_ORIGIN = resolveAppLinkOrigin(process.env.EXPO_PUBLIC_APP_LINK_ORIGIN);

export function createReportShareUrl(reportId: number): string {
  if (!Number.isSafeInteger(reportId) || reportId < 1) {
    throw new RangeError('A report share URL requires a positive safe integer report ID.');
  }

  return `${REPORT_SHARE_ORIGIN}/report/${reportId}`;
}
