export type PartnerServiceType = 'MOVING_PARTNER' | 'INTERIOR_PARTNER';
export interface PartnerFeedRequest {
  path: string;
  apartmentId: number;
  sessionVersion: number;
  queryKey: readonly ['advertising', 'partners', number, number, PartnerServiceType | 'ALL'];
}
export interface DisabledPartnerFeed {
  mode: 'DISABLED';
  displayEnabled: false;
  asOf: string;
  apartmentId: number;
  districtCode: string;
  items: readonly never[];
  nextCursor: null;
  hasMore: false;
  policy: { maxCount: null; minRepeatMs: null };
}
export type PartnerFeedTransport = (
  path: string,
  init: RequestInit,
  options: { expectedSessionVersion: number },
) => Promise<Response>;

const SEOUL_DISTRICTS = new Set([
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
export function canRequestPartnerFeed(input: {
  core: boolean;
  authenticated: boolean;
  enabled: boolean;
}): boolean {
  return !input.core && input.authenticated && input.enabled;
}
export function buildPartnerFeedRequest(
  apartmentId: number,
  serviceType: PartnerServiceType | null,
  sessionVersion: number,
): PartnerFeedRequest | null {
  if (
    !Number.isSafeInteger(apartmentId) ||
    apartmentId < 1 ||
    !Number.isSafeInteger(sessionVersion) ||
    sessionVersion < 0 ||
    (serviceType !== null && serviceType !== 'MOVING_PARTNER' && serviceType !== 'INTERIOR_PARTNER')
  )
    return null;
  const params = new URLSearchParams({ apartmentId: String(apartmentId) });
  if (serviceType !== null) params.set('serviceType', serviceType);
  params.set('size', '20');
  return {
    path: `/api/v1/advertising/partners?${params.toString()}`,
    apartmentId,
    sessionVersion,
    queryKey: ['advertising', 'partners', sessionVersion, apartmentId, serviceType ?? 'ALL'],
  };
}
function object(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}
function readDisabled(body: unknown, apartmentId: number): DisabledPartnerFeed | null {
  const envelope = object(body);
  const data = object(envelope?.data);
  const policy = object(data?.policy);
  if (
    envelope?.success !== true ||
    envelope.code !== 'PARTNER_FEED_SUCCESS' ||
    !data ||
    data.mode !== 'DISABLED' ||
    data.displayEnabled !== false ||
    data.apartmentId !== apartmentId ||
    typeof data.districtCode !== 'string' ||
    !SEOUL_DISTRICTS.has(data.districtCode) ||
    !Array.isArray(data.items) ||
    data.items.length !== 0 ||
    data.nextCursor !== null ||
    data.hasMore !== false ||
    !policy ||
    policy.maxCount !== null ||
    policy.minRepeatMs !== null ||
    typeof data.asOf !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T/.test(data.asOf) ||
    !Number.isFinite(Date.parse(data.asOf))
  )
    return null;
  return {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf: data.asOf,
    apartmentId,
    districtCode: data.districtCode,
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null },
  };
}
function assertNotAborted(signal?: AbortSignal): void {
  if (signal?.aborted) {
    const error = new Error('제휴 업체 조회가 취소되었습니다.');
    error.name = 'AbortError';
    throw error;
  }
}
/** App DISABLED contract only; admin-preview/active rows never become an AdvertisingSource. */
export async function fetchPartnerFeed(
  request: PartnerFeedRequest,
  transport: PartnerFeedTransport,
  signal?: AbortSignal,
): Promise<DisabledPartnerFeed> {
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
  const result = response.ok ? readDisabled(body, request.apartmentId) : null;
  if (!result) throw new Error('제휴 업체 조회 응답을 확인하지 못했습니다.');
  return result;
}
