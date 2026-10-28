import {
  fetchListingFeed,
  type ListingFeedRequest,
  type ListingFeedTransport,
} from './listingFeed';
export function listingFeedQueryOptions(
  request: ListingFeedRequest | null,
  transport: ListingFeedTransport,
) {
  return {
    queryKey: request?.queryKey ?? (['advertising', 'listings', 'blocked'] as const),
    enabled: request !== null,
    queryFn: ({ signal }: { signal: AbortSignal }) => {
      if (!request) throw new Error('매물 조회 문맥이 없습니다.');
      return fetchListingFeed(request, transport, signal);
    },
    retry: false as const,
    gcTime: 0,
    staleTime: 30_000,
    refetchOnWindowFocus: false,
    throwOnError: false as const,
    placeholderData: undefined,
  };
}
