import {
  fetchPresaleFeed,
  type PresaleFeedRequest,
  type PresaleFeedTransport,
  type PresaleFeed,
} from './presaleFeed';

/** LIVE만 재검증한다. request=null인 비활성/백그라운드 화면은 요청하지 않는다. */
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
    refetchInterval: (query: { state: { data?: PresaleFeed } }) =>
      request !== null && query.state.data?.mode === 'LIVE' ? 20_000 : false,
    refetchIntervalInBackground: false,
    throwOnError: false as const,
  };
}
