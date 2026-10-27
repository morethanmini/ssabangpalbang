import type { MatchingImpactWarning } from '@/api/apartments';

/**
 * 상세 화면 일회성 안내(등록·저장·전환 결과와 매칭 경고). 이전 화면이 navigate 의 state 로 넘깁니다.
 * 상세는 이 값을 한 번 읽어 화면 상태로 옮긴 뒤 주소 기록의 state 를 비워(replace) 새로고침·뒤로가기 후
 * 다시 뜨지 않게 합니다.
 */
export interface ApartmentDetailLocationState {
  matchingWarning?: MatchingImpactWarning | null;
  notice?: 'created' | 'updated' | 'converted';
}

const NOTICES = ['created', 'updated', 'converted'] as const;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** location.state → 보여 줄 안내. 보여 줄 게 없으면 null(비울 state 도 없음) */
export function readDetailFlash(state: unknown): ApartmentDetailLocationState | null {
  if (!isRecord(state)) return null;
  const notice = (NOTICES as readonly unknown[]).includes(state.notice)
    ? (state.notice as ApartmentDetailLocationState['notice'])
    : undefined;
  const matchingWarning = isRecord(state.matchingWarning)
    ? (state.matchingWarning as unknown as MatchingImpactWarning)
    : undefined;
  if (!notice && !matchingWarning) return null;
  const flash: ApartmentDetailLocationState = {};
  if (notice) flash.notice = notice;
  if (matchingWarning) flash.matchingWarning = matchingWarning;
  return flash;
}
