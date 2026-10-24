import { buildAdContext, type AdPlacement, type AdScreenContext } from './adModel';

export interface PresaleFeedRequest {
  path: string;
  queryKey: readonly [
    'advertising',
    'presale',
    number,
    'map' | 'list',
    number,
    number,
    number,
    number,
  ];
  sessionVersion: number;
}

/** 현재 계약은 비공개. 활성 응답을 추가하기 전 공개 조건을 별도로 재확인한다. */
export interface DisabledPresaleFeed {
  mode: 'DISABLED';
  displayEnabled: false;
  asOf: string;
  items: readonly never[];
  nextCursor: null;
  hasMore: false;
  policy: { maxCount: null; minRepeatMs: null; listGap: null };
}

export type PresaleFeedTransport = (
  path: string,
  init: RequestInit,
  options: { expectedSessionVersion: number },
) => Promise<Response>;

export function canRequestPresaleFeed(input: {
  core: boolean;
  authenticated: boolean;
  enabled: boolean;
  placement: AdPlacement;
}): boolean {
  return (
    !input.core &&
    input.authenticated &&
    input.enabled &&
    (input.placement === 'map' || input.placement === 'list')
  );
}

export function buildPresaleFeedRequest(
  context: AdScreenContext,
  sessionVersion: number,
): PresaleFeedRequest | null {
  if (!Number.isSafeInteger(sessionVersion) || sessionVersion < 0) return null;
  const screen = buildAdContext(context);
  if (!screen || screen.placement === 'detail' || !screen.bounds) return null;
  const [east, north] = screen.bounds.ne;
  const [west, south] = screen.bounds.sw;
  // buildAdContext has validated exact tuple length/finite values.
  if (east === undefined || north === undefined || west === undefined || south === undefined)
    return null;
  const params = new URLSearchParams({
    placement: screen.placement.toUpperCase(),
    west: String(west),
    south: String(south),
    east: String(east),
    north: String(north),
    size: '20',
  });
  return {
    path: `/api/v1/advertising/presale-campaigns?${params.toString()}`,
    queryKey: [
      'advertising',
      'presale',
      sessionVersion,
      screen.placement,
      west,
      south,
      east,
      north,
    ],
    sessionVersion,
  };
}

function object(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

function readDisabledFeed(body: unknown): DisabledPresaleFeed | null {
  const envelope = object(body);
  const data = object(envelope?.data);
  const policy = object(data?.policy);
  if (
    envelope?.success !== true ||
    envelope.code !== 'CAMPAIGN_FEED_SUCCESS' ||
    !data ||
    data.mode !== 'DISABLED' ||
    data.displayEnabled !== false ||
    !Array.isArray(data.items) ||
    data.items.length !== 0 ||
    data.nextCursor !== null ||
    data.hasMore !== false ||
    !policy ||
    policy.maxCount !== null ||
    policy.minRepeatMs !== null ||
    policy.listGap !== null ||
    typeof data.asOf !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T/.test(data.asOf) ||
    !Number.isFinite(Date.parse(data.asOf))
  )
    return null;
  // Never retain raw entities, contacts, preview rows or unknown server fields in Query cache.
  return {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf: data.asOf,
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null, listGap: null },
  };
}

function assertNotAborted(signal?: AbortSignal): void {
  // RN의 abort-controller polyfill에는 throwIfAborted/DOMException이 없다.
  if (signal?.aborted) {
    const error = new Error('광고 조회가 취소되었습니다.');
    error.name = 'AbortError';
    throw error;
  }
}

export async function fetchPresaleFeed(
  request: PresaleFeedRequest,
  transport: PresaleFeedTransport,
  signal?: AbortSignal,
): Promise<DisabledPresaleFeed> {
  assertNotAborted(signal);
  const response = await transport(
    request.path,
    {
      method: 'GET',
      headers: { Accept: 'application/json' },
      cache: 'no-store',
      credentials: 'omit',
      signal,
    },
    { expectedSessionVersion: request.sessionVersion },
  );
  assertNotAborted(signal);
  const body: unknown = await response.json().catch(() => null);
  assertNotAborted(signal);
  const result = response.ok ? readDisabledFeed(body) : null;
  if (!result) throw new Error('광고 조회 응답을 확인하지 못했습니다.');
  return result;
}
