import { useQuery } from '@tanstack/react-query';
import { useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useState } from 'react';
import { AppState } from 'react-native';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';
import { canRequestListingFeed, buildListingFeedRequest } from './listingFeed';
import { listingFeedQueryOptions } from './listingFeedQuery';
import type { ListingContext, ListingFilterValues } from './listingModel';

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

/** Status only. No private preview/active payload is ever injected into an AdvertisingSource. */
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
  const request =
    allowed && context ? buildListingFeedRequest(context, filters, sessionVersion) : null;
  const query = useQuery(listingFeedQueryOptions(request, authenticatedFetch));
  return { requestEnabled: request !== null, status: query.status };
}
