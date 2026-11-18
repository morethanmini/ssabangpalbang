import {
  buildAdContext,
  type AdPlacement,
  type AdScreenContext,
  type SponsoredContent,
} from './adModel';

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

/** 서버 delivery gate가 닫힌 응답은 정책과 후보를 갖지 않는다. */
export interface DisabledPresaleFeed {
  mode: 'DISABLED';
  displayEnabled: false;
  asOf: string;
  items: readonly never[];
  nextCursor: null;
  hasMore: false;
  policy: { maxCount: null; minRepeatMs: null; listGap: null };
}

export interface PublicPresaleAd extends SponsoredContent {
  campaignId: number;
  revision: number;
  category: 'PRESALE';
  campaignType: 'PRESALE' | 'UNSOLD';
}
export interface LivePresaleFeed {
  mode: 'LIVE';
  displayEnabled: true;
  asOf: string;
  /** 최초 페이지 요청 시작 시각. 느린 응답을 새 응답으로 취급하지 않는다. */
  requestStartedAt: number;
  items: readonly PublicPresaleAd[];
  nextCursor: number | null;
  hasMore: boolean;
  policy: { maxCount: number; minRepeatMs: number; listGap: number };
}
export type PresaleFeed = DisabledPresaleFeed | LivePresaleFeed;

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

const SEOUL = new Set([
  '11',
  '11110',
  '11140',
  '11170',
  '11200',
  '11215',
  '11230',
  '11260',
  '11290',
  '11305',
  '11320',
  '11350',
  '11380',
  '11410',
  '11440',
  '11470',
  '11500',
  '11530',
  '11545',
  '11560',
  '11590',
  '11620',
  '11650',
  '11680',
  '11710',
  '11740',
]);
const positiveId = (v: unknown): v is number => Number.isSafeInteger(v) && (v as number) > 0;
const text = (v: unknown, max: number): v is string =>
  typeof v === 'string' &&
  v.trim().length > 0 &&
  v.length <= max &&
  !/[\u0000-\u001f\u007f]/.test(v);
const instant = (v: unknown): v is string =>
  typeof v === 'string' && /^\d{4}-\d{2}-\d{2}T/.test(v) && Number.isFinite(Date.parse(v));

function readLiveFeed(
  body: unknown,
  request: PresaleFeedRequest,
  started: number,
): LivePresaleFeed | null {
  const envelope = object(body),
    data = object(envelope?.data),
    policy = object(data?.policy);
  const placement = request.queryKey[3];
  if (
    envelope?.success !== true ||
    envelope.code !== 'CAMPAIGN_FEED_SUCCESS' ||
    !data ||
    data.mode !== 'LIVE' ||
    data.displayEnabled !== true ||
    !instant(data.asOf) ||
    !Array.isArray(data.items) ||
    data.items.length > 20 ||
    typeof data.hasMore !== 'boolean' ||
    (data.hasMore ? !positiveId(data.nextCursor) : data.nextCursor !== null) ||
    !policy ||
    policy.maxCount !== (placement === 'map' ? 3 : 2) ||
    policy.minRepeatMs !== 600_000 ||
    policy.listGap !== 6
  )
    return null;
  const items: PublicPresaleAd[] = [];
  for (const raw of data.items) {
    const a = object(raw),
      p = object(a?.location);
    if (
      !a ||
      !positiveId(a.campaignId) ||
      !positiveId(a.revision) ||
      a.id !== `presale-${a.campaignId}` ||
      a.category !== 'PRESALE' ||
      (a.campaignType !== 'PRESALE' && a.campaignType !== 'UNSOLD') ||
      !text(a.advertiserName, 200) ||
      !text(a.title, 200) ||
      !text(a.description, 2000) ||
      !text(a.actionLabel, 100) ||
      a.status !== 'APPROVED' ||
      a.businessActive !== true ||
      !instant(a.startsAt) ||
      !instant(a.endsAt) ||
      !(
        Date.parse(a.startsAt) <= Date.parse(data.asOf) &&
        Date.parse(data.asOf) < Date.parse(a.endsAt)
      ) ||
      !Array.isArray(a.placements) ||
      !a.placements.includes(placement) ||
      !a.placements.every((v) => v === 'map' || v === 'list') ||
      !Array.isArray(a.regionCodes) ||
      !a.regionCodes.length ||
      !a.regionCodes.every((v) => typeof v === 'string' && SEOUL.has(v)) ||
      !p ||
      typeof p.longitude !== 'number' ||
      typeof p.latitude !== 'number' ||
      !Number.isFinite(p.longitude) ||
      !Number.isFinite(p.latitude) ||
      p.longitude < request.queryKey[4] ||
      p.longitude > request.queryKey[6] ||
      p.latitude < request.queryKey[5] ||
      p.latitude > request.queryKey[7]
    )
      return null;
    items.push({
      campaignId: a.campaignId,
      revision: a.revision,
      id: a.id as string,
      category: 'PRESALE',
      measurementSource: 'LIVE',
      campaignType: a.campaignType,
      advertiserName: a.advertiserName,
      title: a.title,
      description: a.description,
      actionLabel: a.actionLabel,
      status: 'APPROVED',
      businessActive: true,
      startsAt: a.startsAt,
      endsAt: a.endsAt,
      placements: [...a.placements] as AdPlacement[],
      regionCodes: [...a.regionCodes] as string[],
      location: { longitude: p.longitude, latitude: p.latitude },
    });
  }
  return {
    mode: 'LIVE',
    displayEnabled: true,
    asOf: data.asOf,
    requestStartedAt: started,
    items,
    hasMore: data.hasMore,
    nextCursor: data.nextCursor as number | null,
    policy: { maxCount: policy.maxCount as number, minRepeatMs: 600_000, listGap: 6 },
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
): Promise<PresaleFeed> {
  const started = Date.now(),
    items: PublicPresaleAd[] = [],
    seen = new Set<number>();
  let cursor: number | null = null,
    first: LivePresaleFeed | null = null;
  for (let page = 0; page < 5; page++) {
    assertNotAborted(signal);
    const response = await transport(
      request.path + (cursor === null ? '' : `&beforeId=${cursor}`),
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
    const disabled = response.ok ? readDisabledFeed(body) : null;
    if (disabled && page === 0) return disabled;
    const result = response.ok ? readLiveFeed(body, request, started) : null;
    if (
      !result ||
      (first && JSON.stringify(first.policy) !== JSON.stringify(result.policy)) ||
      (cursor !== null && result.nextCursor !== null && result.nextCursor >= cursor)
    )
      throw new Error('광고 조회 응답을 확인하지 못했습니다.');
    for (const item of result.items) {
      if (
        seen.has(item.campaignId) ||
        (cursor !== null && item.campaignId >= cursor) ||
        (result.nextCursor !== null && item.campaignId < result.nextCursor)
      )
        throw new Error('광고 조회 응답을 확인하지 못했습니다.');
      seen.add(item.campaignId);
      items.push(item);
    }
    first ??= result;
    // 가장 이른 서버 기준을 사용해 페이지 경계에서 만료 시간을 연장하지 않는다.
    const merged = { ...result, asOf: first.asOf, items };
    if (!result.hasMore || page === 4) return merged;
    cursor = result.nextCursor;
  }
  throw new Error('광고 조회 응답을 확인하지 못했습니다.');
}
