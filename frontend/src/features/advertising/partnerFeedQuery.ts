import {
  fetchPartnerFeed,
  type PartnerFeedRequest,
  type PartnerFeedTransport,
} from './partnerFeed';

export function partnerFeedQueryOptions(
  request: PartnerFeedRequest | null,
  transport: PartnerFeedTransport,
) {
  return {
    queryKey: request?.queryKey ?? (['advertising', 'partners', 'blocked'] as const),
    enabled: request !== null,
    queryFn: ({ signal }: { signal: AbortSignal }) => {
      if (!request) throw new Error('제휴 조회 문맥이 없습니다.');
      return fetchPartnerFeed(request, transport, signal);
    },
    retry: false as const,
    staleTime: 30_000,
    gcTime: 0,
    refetchOnWindowFocus: false,
    throwOnError: false as const,
  };
}
