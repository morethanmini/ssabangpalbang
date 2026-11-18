import { useCallback, useRef } from 'react';

/**
 * 변경 요청 중복 방지. 버튼 loading·isPending 은 다음 렌더에 반영되므로, 같은 틱의 더블클릭·Enter 연타는
 * ref 로 먼저 막습니다. run 에 넘긴 비동기 작업이 끝나면(성공·실패 모두) 다시 열립니다.
 */
export function useSingleFlight() {
  const running = useRef(false);
  return useCallback(async (task: () => Promise<unknown>) => {
    if (running.current) return;
    running.current = true;
    try {
      await task();
    } finally {
      running.current = false;
    }
  }, []);
}
