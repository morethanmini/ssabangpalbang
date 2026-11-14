// 인증 저장소와 위치 처리기의 순환 의존을 피하는 세션 식별자. 토큰은 보관하지 않는다.
let current: string | null = null;
const listeners = new Set<() => void>();
export const getLocationConsentSession = () => current;
export function setLocationConsentSession(next: string | null) {
  if (next === current) return;
  current = next;
  listeners.forEach((listener) => listener());
}
export function subscribeLocationConsentSession(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}
