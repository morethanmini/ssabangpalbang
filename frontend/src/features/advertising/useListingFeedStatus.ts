import { useInfiniteQuery } from '@tanstack/react-query';
import { useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useId, useState } from 'react';
import { AppState } from 'react-native';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';
import { canRequestListingFeed, buildListingFeedRequest } from './listingFeed';
import { listingLiveQueryOptions } from './listingFeedQuery';
import { currentListingFeed, listingCardForDisplay } from './listingLive';
import type { ListingCardModel, ListingContext, ListingFilterValues } from './listingModel';
import type { ListingSectionMode } from './listingAccess';

export interface ListingLivePresentation {
  items: readonly ListingCardModel[];
  mode: ListingSectionMode;
  scopeKey: string;
  hiddenIds: readonly string[];
  hasMore: boolean;
  loadingMore: boolean;
  retrying: boolean;
  retry: () => void;
  loadMore: () => void;
  hide: (id: string) => Promise<void>;
}

export function useListingScreenActivity() {
  const [focused, setFocused] = useState(false),
    [foreground, setForeground] = useState(AppState.currentState === 'active');
  useFocusEffect(
    useCallback(() => {
      setFocused(true);
      return () => setFocused(false);
    }, []),
  );
  useEffect(() => {
    const subscription = AppState.addEventListener('change', (value) =>
      setForeground(value === 'active'),
    );
    return () => subscription.remove();
  }, []);
  return focused && foreground;
}

/** Public listing data stays separate from global presale/partner policies and development fixtures. */
export function useListingFeedStatus(
  context: ListingContext | null,
  filters: ListingFilterValues,
  enabled: boolean,
) {
  const status = useAuthStore((state) => state.status),
    accessToken = useAuthStore((state) => state.accessToken),
    sessionVersion = useAuthStore((state) => state.sessionVersion);
  const allowed = canRequestListingFeed({
    core: isCoreTrack,
    authenticated: status === 'authenticated' && accessToken !== null,
    enabled,
    context,
  });
  const initialRequest =
    allowed && context ? buildListingFeedRequest(context, filters, sessionVersion) : null;
  const instance = useId();
  const signature = JSON.stringify([sessionVersion, allowed, initialRequest?.queryKey]);
  const [activation, setActivation] = useState({ signature, generation: 0 });
  // Conditional state adjustment discards this render before children can show an old activation.
  const currentActivation =
    activation.signature === signature
      ? activation
      : { signature, generation: activation.generation + 1 };
  if (currentActivation !== activation) setActivation(currentActivation);
  const scopeKey = `${instance}:${currentActivation.generation}`;
  const request = initialRequest
    ? { ...initialRequest, queryKey: [...initialRequest.queryKey, scopeKey] }
    : null;
  const [now, setNow] = useState(Date.now);
  const refresh = useCallback(() => setNow(Date.now()), []);
  const query = useInfiniteQuery(listingLiveQueryOptions(request, authenticatedFetch, refresh));
  const [hidden, setHidden] = useState<{ scopeKey: string; ids: string[] }>({
    scopeKey: '',
    ids: [],
  });
  const hiddenIds = hidden.scopeKey === scopeKey ? hidden.ids : [];
  const apartmentId = context?.placement === 'DETAIL' ? context.apartmentId : 0;
  const live = currentListingFeed(
    query.data?.pages,
    request !== null,
    query.isError,
    now,
    apartmentId,
  );
  const requestEnabled = request !== null;
  const hasLiveData = query.data?.pages.some((p) => p.mode === 'LIVE') === true;
  useEffect(() => {
    if (!hasLiveData || !requestEnabled) return;
    const timer = setInterval(refresh, 1000);
    return () => clearInterval(timer);
  }, [hasLiveData, requestEnabled, refresh]);
  const items =
    live?.items
      .filter((item) => !hiddenIds.includes(`listing-${item.listingId}`))
      .map(listingCardForDisplay) ?? [];
  const mode: ListingSectionMode =
    request === null
      ? 'DISABLED'
      : query.isError
        ? 'ERROR'
        : query.isPending
          ? 'LOADING'
          : live
            ? 'READY'
            : query.isFetching
              ? 'LOADING'
              : 'DISABLED';
  const presentation: ListingLivePresentation = {
    items,
    mode,
    scopeKey,
    hiddenIds,
    hasMore: live !== null && query.hasNextPage,
    loadingMore: query.isFetchingNextPage,
    retrying: query.isFetching,
    retry: () => {
      if (request && !query.isFetching) void query.refetch();
    },
    loadMore: () => {
      if (live && query.hasNextPage && !query.isFetching) void query.fetchNextPage();
    },
    hide: async (id) => {
      if (!live?.items.some((item) => `listing-${item.listingId}` === id))
        throw new Error('현재 매물을 확인하지 못했습니다.');
      setHidden((previous) => ({
        scopeKey,
        ids: [...new Set([...(previous.scopeKey === scopeKey ? previous.ids : []), id])],
      }));
    },
  };
  return { ...presentation, requestEnabled: request !== null, status: query.status };
}
