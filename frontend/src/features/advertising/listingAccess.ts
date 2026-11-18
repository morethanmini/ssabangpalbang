import type { ListingContext } from './listingModel';

export function listingPreviewAvailable(development: boolean, core: boolean): boolean {
  return development === true && core === false;
}
type RouteDescriptor =
  | { kind: 'CORE_BLOCKED' | 'AUTH_REQUIRED' | 'INVALID' | 'INACTIVE' }
  | {
      kind: 'REQUEST';
      listingId: number;
      queryKey: readonly ['advertising', 'listing-detail', number, number];
    };
export function listingRouteDescriptor(input: {
  rawId: unknown;
  core: boolean;
  authenticated: boolean;
  enabled: boolean;
  sessionVersion: number;
}): RouteDescriptor {
  if (input.core) return { kind: 'CORE_BLOCKED' };
  if (!input.authenticated) return { kind: 'AUTH_REQUIRED' };
  if (
    typeof input.rawId !== 'string' ||
    !/^[1-9][0-9]*$/.test(input.rawId) ||
    !Number.isSafeInteger(Number(input.rawId)) ||
    !Number.isSafeInteger(input.sessionVersion) ||
    input.sessionVersion < 0
  )
    return { kind: 'INVALID' };
  if (!input.enabled) return { kind: 'INACTIVE' };
  const listingId = Number(input.rawId);
  return {
    kind: 'REQUEST',
    listingId,
    queryKey: ['advertising', 'listing-detail', input.sessionVersion, listingId],
  };
}
export type ListingSectionMode = 'DISABLED' | 'READY' | 'LOADING' | 'ERROR';
export function listingSectionState(
  mode: ListingSectionMode,
  visibleCount: number,
  placement: ListingContext['placement'] = 'DETAIL',
) {
  if (placement !== 'DETAIL') return 'HIDDEN';
  if (mode === 'LOADING' || mode === 'ERROR') return mode;
  if (mode !== 'READY' || !Number.isSafeInteger(visibleCount) || visibleCount < 0) return 'HIDDEN';
  return visibleCount === 0 ? 'EMPTY' : 'READY';
}
