import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useRef } from 'react';

import { isNotFoundError } from '@/api/apiErrors';
import {
  geocodeGapRecommendations,
  getGapRecommendations,
  transactionGapKeys,
  type GapRecommendation,
} from '@/api/transactionGaps';
import { useSingleFlight } from '@/hooks/useSingleFlight';

import { shouldAutoGeocode, type RecommendationState } from './recommendation';

/**
 * POST .../geocode(카카오 호출은 서버가 판단) → 응답을 바로 캐시에 넣고 GET 을 무효화해 다시 조회합니다.
 * 실패(503 포함)면 던지고 GET 은 건드리지 않습니다(자동 재시도 없음).
 */
export async function refreshGapRecommendations(
  queryClient: QueryClient,
  aptSeq: string,
  force: boolean,
): Promise<GapRecommendation> {
  const data = await geocodeGapRecommendations(aptSeq, { force });
  const queryKey = transactionGapKeys.recommendations(aptSeq);
  queryClient.setQueryData(queryKey, data);
  await queryClient.invalidateQueries({ queryKey });
  return data;
}

export interface GapRecommendationApi {
  state: RecommendationState;
  /** POST(force 없음) 다시 — FAILED·503 뒤 "다시 시도" */
  retry: () => void;
  /** POST force=true — "주소로 다시 찾기" */
  forceRefresh: () => void;
  /** GET 다시 */
  reload: () => void;
}

/**
 * 작업 화면 거리 추천. GET → NOT_GEOCODED 또는 stale 이면 POST(force 없음)를 이 마운트에서 aptSeq 당 1회만 자동으로 부릅니다
 * (WorkspaceView 는 aptSeq 로 key 가 바뀌어 다시 마운트됩니다). FAILED·503 은 자동 재시도하지 않습니다.
 * GET 404(추천 API 가 없는 옛 서버)는 unsupported 로 두고 화면 나머지는 그대로 동작합니다.
 * enabled=false(남은 결손 묶음이 없음)면 GET·POST 모두 부르지 않습니다.
 */
export function useGapRecommendation(aptSeq: string, enabled: boolean): GapRecommendationApi {
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const query = useQuery({
    queryKey: transactionGapKeys.recommendations(aptSeq),
    queryFn: () => getGapRecommendations(aptSeq),
    enabled,
  });
  const {
    mutateAsync,
    isPending,
    error: geocodeError,
    reset,
  } = useMutation({
    mutationFn: (force: boolean) => refreshGapRecommendations(queryClient, aptSeq, force),
  });

  const run = useCallback(
    (force: boolean) =>
      void singleFlight(() =>
        mutateAsync(force).catch(() => {
          // 오류는 mutation error 로 안내합니다(자동 재시도 없음)
        }),
      ),
    [mutateAsync, singleFlight],
  );

  const autoTried = useRef<string | null>(null);
  const data = query.data ?? null;
  useEffect(() => {
    if (!enabled || !shouldAutoGeocode(data, autoTried.current === aptSeq)) return;
    autoTried.current = aptSeq;
    run(false);
  }, [aptSeq, data, enabled, run]);

  const unsupported = isNotFoundError(query.error);
  return {
    state: {
      data: unsupported ? null : data,
      loading: enabled && query.isLoading,
      geocoding: isPending,
      unsupported,
      loadError: unsupported ? null : query.error,
      geocodeError: isPending ? null : geocodeError,
    },
    retry: () => {
      reset();
      run(false);
    },
    forceRefresh: () => {
      reset();
      run(true);
    },
    reload: () => void query.refetch(),
  };
}
