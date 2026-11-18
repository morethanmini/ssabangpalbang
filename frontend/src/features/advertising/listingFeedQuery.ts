import {
  fetchListingFeed,
  buildListingFeedRequest,
  type ListingFeed,
  type ListingFeedRequest,
  type ListingFeedTransport,
} from './listingFeed';
import { fetchListingDetail, type ListingDetailResult } from './listingLive';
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

/** Activation-specific keys are supplied by the real screen, never by a token or user identifier. */
export function listingLiveQueryOptions(
  request: ListingFeedRequest | null,
  transport: ListingFeedTransport,
  beforePublish?: () => void,
) {
  return {
    queryKey: request?.queryKey ?? ['advertising', 'listings', 'inactive'],
    enabled: request !== null,
    initialPageParam: undefined as number | undefined,
    queryFn: async ({
      signal,
      pageParam,
    }: {
      signal: AbortSignal;
      pageParam: number | undefined;
    }) => {
      if (!request) throw new Error('매물 조회 문맥이 없습니다.');
      const page = buildListingFeedRequest(
        request.context,
        request.filters,
        request.sessionVersion,
        pageParam,
      );
      if (!page) throw new Error('매물 페이지를 확인하지 못했습니다.');
      const result = await fetchListingFeed(page, transport, signal);
      beforePublish?.();
      return result;
    },
    getNextPageParam: (last: ListingFeed) =>
      last.mode === 'LIVE' && last.hasMore ? (last.nextCursor ?? undefined) : undefined,
    retry: false as const,
    gcTime: 0,
    staleTime: 0,
    placeholderData: undefined,
    refetchOnWindowFocus: false,
    refetchInterval: (query: { state: { data?: { pages: ListingFeed[] } } }) =>
      request !== null && query.state.data?.pages.some((p) => p.mode === 'LIVE') ? 20_000 : false,
    refetchIntervalInBackground: false,
    throwOnError: false as const,
  };
}
export function listingDetailQueryOptions(
  request: { listingId: number; sessionVersion: number; queryKey: readonly unknown[] } | null,
  transport: ListingFeedTransport,
  beforePublish?: () => void,
) {
  return {
    queryKey: request?.queryKey ?? ['advertising', 'listing-detail', 'inactive'],
    enabled: request !== null,
    queryFn: async ({ signal }: { signal: AbortSignal }) => {
      if (!request) throw new Error('매물 상세 조회 문맥이 없습니다.');
      const result = await fetchListingDetail(
        request.listingId,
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
    refetchInterval: (query: { state: { data?: ListingDetailResult } }) =>
      request !== null && query.state.data?.mode === 'LIVE' ? 20_000 : false,
    refetchIntervalInBackground: false,
    throwOnError: false as const,
  };
}
