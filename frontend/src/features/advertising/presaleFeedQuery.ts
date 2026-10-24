import {
  fetchPresaleFeed,
  type PresaleFeedRequest,
  type PresaleFeedTransport,
} from './presaleFeed';

/** 비활성 상태 조회의 통신 정책. 광고 노출 수/빈도 정책을 정하는 값이 아니다. */
export function presaleFeedQueryOptions(
  request: PresaleFeedRequest | null,
  transport: PresaleFeedTransport,
) {
  return {
    queryKey: request?.queryKey ?? (['advertising', 'presale', 'blocked'] as const),
    enabled: request !== null,
    queryFn: ({ signal }: { signal: AbortSignal }) => {
      if (!request) throw new Error('광고 조회 문맥이 없습니다.');
      return fetchPresaleFeed(request, transport, signal);
    },
    retry: false as const,
    staleTime: 30_000,
    gcTime: 0,
    refetchOnWindowFocus: false,
    throwOnError: false as const,
  };
}
