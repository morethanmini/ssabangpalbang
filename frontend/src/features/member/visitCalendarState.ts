/** 캐시된 0건도 유효한 응답이다. 네트워크 오류와 실제 빈 달력을 혼동하지 않는다. */
export function visitCalendarState(enabled: boolean, count: number | undefined, failed: boolean) {
  if (!enabled) return 'disabled';
  if (count !== undefined) return failed ? 'stale' : 'ready';
  return failed ? 'error' : 'loading';
}
