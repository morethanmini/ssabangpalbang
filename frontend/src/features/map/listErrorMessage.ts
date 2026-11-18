/**
 * 지도 목록(검색·지도 영역 조회) 실패를 화면 문구로 바꿉니다.
 *
 * 서버가 보낸 안내(예: 조회 영역이 너무 넓음)는 사용자가 할 행동이 담겨 있어 그대로 보여 주지만,
 * 네트워크가 끊겼을 때 fetch 가 던지는 오류("fetch failed: java.net.UnknownHostException ...",
 * "Network request failed")나 시간 초과는 내부 원문이 그대로 보이지 않게 연결 안내로 바꿉니다.
 * QA-004 core 회귀에서 오프라인 검색 시 원문이 노출된 결함을 고친 것입니다.
 */
export const NETWORK_ERROR_MESSAGE = '인터넷 연결을 확인한 뒤 다시 시도해 주세요.';

const NETWORK_ERROR_PATTERN =
  /network request failed|fetch failed|unknownhost|unable to resolve host|failed to connect|timeout|timed out|요청 시간이/i;

export function isNetworkFailure(error: unknown): boolean {
  if (error instanceof TypeError) return true;
  if (!(error instanceof Error)) return false;
  if (error.name === 'FetchTimeoutError') return true;
  return NETWORK_ERROR_PATTERN.test(error.message);
}

/** 화면에 보여 줄 문구. null 이면 화면의 기본 실패 문구를 씁니다. */
export function toListErrorMessage(error: unknown): string | null {
  if (isNetworkFailure(error)) return NETWORK_ERROR_MESSAGE;
  if (error instanceof Error && error.message.trim().length > 0) return error.message;
  return null;
}
