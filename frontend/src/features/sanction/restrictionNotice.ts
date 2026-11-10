/**
 * 서버가 소통 제한으로 쓰기를 거절했을 때(403 COMMUNICATION_RESTRICTED, STOMP /user/queue/errors)
 * 어느 화면이든 같은 안내를 띄우는 통로(FE-011, PM-009 "막힌 기능을 누르면 같은 안내").
 * authenticatedFetch·채팅이 부르고, 루트에 마운트한 CommunicationRestrictionNotice 가 실제로 띄운다.
 * (consentPrompt 와 같은 방식이라 lib → features 순환 의존이 생기지 않는다.)
 */

export interface RestrictedReportOptions {
  /**
   * 공통 안내창을 띄울지. 화면이 자기 창으로 이미 안내하고 그 창의 버튼으로 복구까지 하는 경우(채팅)엔 false.
   * 알림창은 하나만 보이므로 공통 창이 그 창을 덮으면 복구 버튼이 사라진다.
   */
  notify?: boolean;
}

type Handler = (restrictedUntil: string | null, options: RestrictedReportOptions) => void;

let handler: Handler | null = null;

export function registerCommunicationRestrictedHandler(next: Handler): () => void {
  handler = next;
  return () => {
    if (handler === next) handler = null;
  };
}

/** 응답 data 에서 restrictedUntil 만 안전하게 꺼낸다. */
export function readRestrictedUntil(data: unknown): string | null {
  if (data && typeof data === 'object' && 'restrictedUntil' in data) {
    const value = (data as { restrictedUntil?: unknown }).restrictedUntil;
    return typeof value === 'string' ? value : null;
  }
  return null;
}

export function reportCommunicationRestricted(
  restrictedUntil: string | null,
  options: RestrictedReportOptions = {},
): void {
  handler?.(restrictedUntil, options);
}
