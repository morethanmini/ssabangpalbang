import {
  normalizeListingContext,
  normalizeListingFilters,
  LISTING_FILTER_KEYS,
  type ListingContext,
  type ListingFilterValues,
} from './listingModel';

export interface ListingFeedRequest {
  path: string;
  context: ListingContext;
  filters: ListingFilterValues;
  sessionVersion: number;
  queryKey: readonly unknown[];
}
export interface ListingWireContext {
  placement: ListingContext['placement'];
  apartmentId: number | null;
  bounds: { west: number; south: number; east: number; north: number } | null;
  filters: ListingFilterValues;
}
export interface DisabledListingFeed {
  mode: 'DISABLED';
  displayEnabled: false;
  asOf: string;
  context: ListingWireContext;
  items: readonly never[];
  nextCursor: null;
  hasMore: false;
  policy: { maxCount: null; minRepeatMs: null };
}
export type ListingFeedTransport = (
  path: string,
  init: RequestInit,
  options: { expectedSessionVersion: number },
) => Promise<Response>;
function object(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}
function keys(value: Record<string, unknown>, allowed: readonly string[]) {
  return Object.keys(value).every((key) => allowed.includes(key));
}
function wire(context: ListingContext, filters: ListingFilterValues): ListingWireContext {
  return {
    placement: context.placement,
    apartmentId: context.placement === 'DETAIL' ? context.apartmentId : null,
    bounds:
      context.placement === 'MAP' || context.placement === 'LIST'
        ? {
            west: context.bounds.sw[0]!,
            south: context.bounds.sw[1]!,
            east: context.bounds.ne[0]!,
            north: context.bounds.ne[1]!,
          }
        : null,
    filters,
  };
}
export function canRequestListingFeed(input: {
  core: boolean;
  authenticated: boolean;
  enabled: boolean;
  context: ListingContext | null;
}): boolean {
  const context = normalizeListingContext(input.context);
  return (
    !input.core &&
    input.authenticated &&
    input.enabled &&
    context !== null &&
    context.placement === 'DETAIL'
  );
}
export function buildListingFeedRequest(
  context: ListingContext,
  filters: ListingFilterValues,
  sessionVersion: number,
): ListingFeedRequest | null {
  const c = normalizeListingContext(context),
    f = normalizeListingFilters(filters);
  if (!c || !f || !Number.isSafeInteger(sessionVersion) || sessionVersion < 0) return null;
  const w = wire(c, f),
    params = new URLSearchParams({ placement: c.placement });
  if (w.apartmentId !== null) params.set('apartmentId', String(w.apartmentId));
  if (w.bounds) for (const [key, value] of Object.entries(w.bounds)) params.set(key, String(value));
  for (const key of LISTING_FILTER_KEYS) if (f[key] !== undefined) params.set(key, f[key]);
  params.set('size', '20');
  return {
    path: '/api/v1/advertising/listings?' + params.toString(),
    context: c,
    filters: f,
    sessionVersion,
    queryKey: [
      'advertising',
      'listings',
      sessionVersion,
      c.placement,
      w.apartmentId,
      w.bounds?.west ?? null,
      w.bounds?.south ?? null,
      w.bounds?.east ?? null,
      w.bounds?.north ?? null,
      ...LISTING_FILTER_KEYS.map((key) => f[key] ?? null),
      null,
    ],
  };
}
function readContext(value: unknown): ListingWireContext | null {
  const raw = object(value);
  if (!raw || !keys(raw, ['placement', 'apartmentId', 'bounds', 'filters'])) return null;
  let context: ListingContext | null = null;
  if (raw.placement === 'MAP' || raw.placement === 'LIST') {
    const b = object(raw.bounds);
    if (!b || !keys(b, ['west', 'south', 'east', 'north']) || raw.apartmentId != null) return null;
    context = normalizeListingContext({
      placement: raw.placement,
      bounds: { sw: [b.west, b.south], ne: [b.east, b.north] },
    });
  } else if (raw.placement === 'DETAIL' && raw.bounds == null)
    context = normalizeListingContext({ placement: 'DETAIL', apartmentId: raw.apartmentId });
  else if (raw.placement === 'FAVORITES' && raw.bounds == null && raw.apartmentId == null)
    context = { placement: 'FAVORITES' };
  const filterObject = object(raw.filters);
  const filters = filterObject && normalizeListingFilters(filterObject);
  return context && filters ? wire(context, filters) : null;
}
function assertNotAborted(signal?: AbortSignal) {
  if (signal?.aborted) {
    const error = new Error('매물 조회가 취소되었습니다.');
    error.name = 'AbortError';
    throw error;
  }
}
export async function fetchListingFeed(
  request: ListingFeedRequest,
  transport: ListingFeedTransport,
  signal?: AbortSignal,
): Promise<DisabledListingFeed> {
  assertNotAborted(signal);
  const response = await transport(
    request.path,
    {
      method: 'GET',
      headers: { Accept: 'application/json' },
      credentials: 'omit',
      cache: 'no-store',
      signal,
    },
    { expectedSessionVersion: request.sessionVersion },
  );
  assertNotAborted(signal);
  const envelope = object(await response.json().catch(() => null));
  assertNotAborted(signal);
  const d = object(envelope?.data),
    policy = object(d?.policy),
    context = readContext(d?.context);
  const asOf = d?.asOf;
  if (
    !response.ok ||
    envelope?.success !== true ||
    envelope.code !== 'LISTING_FEED_SUCCESS' ||
    !d ||
    !keys(d, [
      'mode',
      'displayEnabled',
      'asOf',
      'context',
      'items',
      'nextCursor',
      'hasMore',
      'policy',
    ]) ||
    d.mode !== 'DISABLED' ||
    d.displayEnabled !== false ||
    !Array.isArray(d.items) ||
    d.items.length !== 0 ||
    d.nextCursor !== null ||
    d.hasMore !== false ||
    !policy ||
    !keys(policy, ['maxCount', 'minRepeatMs']) ||
    policy.maxCount !== null ||
    policy.minRepeatMs !== null ||
    !context ||
    JSON.stringify(context) !== JSON.stringify(wire(request.context, request.filters)) ||
    typeof asOf !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?Z$/.test(asOf) ||
    !Number.isFinite(Date.parse(asOf)) ||
    new Date(asOf).toISOString().slice(0, 19) !== asOf.slice(0, 19)
  )
    throw new Error('매물 조회 응답을 확인하지 못했습니다.');
  return {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf,
    context,
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null },
  };
}
export async function fetchListingDetailStatus(
  listingId: number,
  transport: ListingFeedTransport,
  sessionVersion: number,
  signal?: AbortSignal,
): Promise<'UNAVAILABLE'> {
  assertNotAborted(signal);
  if (
    !Number.isSafeInteger(listingId) ||
    listingId < 1 ||
    !Number.isSafeInteger(sessionVersion) ||
    sessionVersion < 0
  )
    throw new Error('매물 번호를 확인해 주세요.');
  const response = await transport(
    '/api/v1/advertising/listings/' + listingId,
    {
      method: 'GET',
      headers: { Accept: 'application/json' },
      credentials: 'omit',
      cache: 'no-store',
      signal,
    },
    { expectedSessionVersion: sessionVersion },
  );
  assertNotAborted(signal);
  const envelope = object(await response.json().catch(() => null));
  assertNotAborted(signal);
  if (
    response.status === 404 &&
    envelope?.success === false &&
    envelope.code === 'LISTING_NOT_FOUND' &&
    envelope.data == null
  )
    return 'UNAVAILABLE';
  throw new Error('매물 상세 응답을 확인하지 못했습니다.');
}
