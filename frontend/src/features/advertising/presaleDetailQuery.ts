import { fetchPresaleDetail, type PresaleDetailResult } from './presaleDetail';
import type { PresaleFeedTransport } from './presaleFeed';

export interface PresaleDetailRequest {
  campaignId: number;
  sessionVersion: number;
  queryKey: readonly (string | number)[];
}
export function presaleDetailQueryOptions(
  request: PresaleDetailRequest | null,
  transport: PresaleFeedTransport,
  beforePublish?: () => void,
) {
  return {
    queryKey: request?.queryKey ?? ['advertising', 'presale-detail', 'inactive'],
    enabled: request !== null,
    queryFn: async ({ signal }: { signal: AbortSignal }) => {
      if (!request) throw new Error('분양 상세 조회 문맥이 없습니다.');
      const result = await fetchPresaleDetail(
        request.campaignId,
        transport,
        request.sessionVersion,
        signal,
      );
      beforePublish?.();
      return result;
    },
    retry: false as const,
    gcTime: 0,
    staleTime: 0,
    placeholderData: undefined,
    refetchOnWindowFocus: false,
    refetchInterval: (query: { state: { data?: PresaleDetailResult } }) =>
      request !== null && query.state.data?.mode === 'LIVE' ? 20_000 : false,
    refetchIntervalInBackground: false,
    throwOnError: false as const,
  };
}
