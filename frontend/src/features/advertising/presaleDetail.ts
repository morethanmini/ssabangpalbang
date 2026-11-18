import type { SponsoredContent } from './adModel';
import { normalizeAdPhotos, type AdPhoto } from './adPhotos';
import type { PresaleFeedTransport } from './presaleFeed';

/** Display-only fields, not CampaignDetails/admin response. No contact or contract data. */
export interface PresaleDetailData {
  campaignId: number;
  siteName: string;
  address?: string | null;
  supply?: {
    totalUnits: number | null;
    availableUnits: number | null;
    asOf?: string | null;
    source?: string | null;
  } | null;
  price?: {
    minWon: string | null;
    maxWon: string | null;
    basis?: string | null;
    asOf?: string | null;
    source?: string | null;
  } | null;
  officialUrl?: string | null;
  officialLinkReviewed: boolean;
}
export interface PresaleDetailModel extends PresaleDetailData {
  photoRevision?: number;
  title: string;
  description: string;
  advertiserName: string;
  status: SponsoredContent['status'];
  businessActive: boolean;
  startsAt: string;
  endsAt: string;
  photos: readonly AdPhoto[];
  representativePhotoId: string | null;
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
const text = (value: unknown, max = 2000): string | null =>
  typeof value === 'string' && value.trim() && value.length <= max ? value.trim() : null;
function day(value: unknown): string | null {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const date = new Date(value);
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value
    ? value
    : null;
}
const count = (n: unknown) => n == null || (Number.isSafeInteger(n) && (n as number) >= 0);
const amount = (n: unknown) =>
  n == null || (typeof n === 'string' && /^(0|[1-9]\d{0,17})$/.test(n));
function officialUrl(value: unknown): string | null {
  if (typeof value !== 'string' || value.length > 2000 || /[\s\\\u0000-\u001f\u007f]/.test(value))
    return null;
  try {
    const url = new URL(value);
    let path = url.pathname;
    for (let i = 0; i < 3; i++) path = decodeURIComponent(path);
    if (
      url.protocol !== 'https:' ||
      url.username ||
      url.password ||
      url.hash ||
      (url.port && url.port !== '443') ||
      !url.hostname.includes('.') ||
      url.hostname.endsWith('.') ||
      url.hostname === 'localhost' ||
      /\.(?:localhost|local|internal)$/i.test(url.hostname) ||
      /^[\d.]+$/.test(url.hostname) ||
      url.hostname.includes(':') ||
      path.toLowerCase().includes('/api/v1/admin')
    )
      return null;
    return url.href;
  } catch {
    return null;
  }
}
export function buildPresaleDetail(ad: SponsoredContent, nowMs: number): PresaleDetailModel | null {
  const d = ad.presale;
  if (
    ad.category !== 'PRESALE' ||
    !d ||
    !Number.isSafeInteger(d.campaignId) ||
    d.campaignId < 1 ||
    ad.id !== 'presale-' + d.campaignId ||
    !ad.regionCodes?.some((code) => SEOUL.has(code)) ||
    !text(d.siteName, 150) ||
    !text(ad.advertiserName, 200)
  )
    return null;
  const s = d.supply,
    p = d.price;
  const supply =
    s &&
    count(s.totalUnits) &&
    count(s.availableUnits) &&
    (s.totalUnits != null || s.availableUnits != null) &&
    !(s.totalUnits != null && s.availableUnits != null && s.availableUnits > s.totalUnits)
      ? {
          totalUnits: s.totalUnits ?? null,
          availableUnits: s.availableUnits ?? null,
          asOf: day(s.asOf),
          source: text(s.source, 500),
        }
      : null;
  const price =
    p &&
    amount(p.minWon) &&
    amount(p.maxWon) &&
    (p.minWon != null || p.maxWon != null) &&
    !(p.minWon != null && p.maxWon != null && BigInt(p.minWon) > BigInt(p.maxWon))
      ? {
          minWon: p.minWon ?? null,
          maxWon: p.maxWon ?? null,
          basis: text(p.basis, 300),
          asOf: day(p.asOf),
          source: text(p.source, 500),
        }
      : null;
  return {
    campaignId: d.campaignId,
    siteName: text(d.siteName, 150)!,
    address: text(d.address, 500),
    supply,
    price,
    title: text(ad.title, 150) ?? '',
    description: text(ad.description) ?? '',
    advertiserName: text(ad.advertiserName, 200)!,
    status: ad.status,
    businessActive: ad.businessActive === true,
    startsAt: ad.startsAt,
    endsAt: ad.endsAt,
    officialUrl: officialUrl(d.officialUrl),
    officialLinkReviewed: d.officialLinkReviewed === true,
    photos: normalizeAdPhotos(ad.photos, nowMs),
    representativePhotoId: text(ad.representativePhotoId, 128),
  };
}
export function presaleAvailable(row: PresaleDetailModel | null, nowMs: number): boolean {
  return (
    !!row &&
    row.status === 'APPROVED' &&
    row.businessActive === true &&
    Number.isFinite(nowMs) &&
    Date.parse(row.startsAt) <= nowMs &&
    nowMs < Date.parse(row.endsAt)
  );
}
function won(raw: string) {
  const n = BigInt(raw),
    groups = (v: bigint) => v.toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  if (n < 10000n) return groups(n) + '원';
  const a = n / 100000000n,
    b = (n % 100000000n) / 10000n,
    c = n % 10000n;
  return (
    [a ? groups(a) + '억' : null, b ? groups(b) + '만' : null, c ? groups(c) : null]
      .filter(Boolean)
      .join(' ') + '원'
  );
}
export function presalePriceLabel(price: PresaleDetailData['price']): string {
  if (!price) return '가격 안내 미제공';
  if (price.minWon != null && price.maxWon != null)
    return price.minWon === price.maxWon
      ? won(price.minWon)
      : won(price.minWon) + ' ~ ' + won(price.maxWon);
  if (price.minWon != null) return won(price.minWon) + '부터';
  return price.maxWon != null ? won(price.maxWon) + ' 이하' : '가격 안내 미제공';
}
export interface OfficialLinkTicket {
  campaignId: number;
  url: string;
  host: string;
}
export function officialLinkTicket(
  row: PresaleDetailModel | null,
  nowMs: number,
): OfficialLinkTicket | null {
  const url = officialUrl(row?.officialUrl);
  return row && presaleAvailable(row, nowMs) && row.officialLinkReviewed === true && url
    ? { campaignId: row.campaignId, url, host: new URL(url).hostname }
    : null;
}
export async function followOfficialLink(
  ticket: OfficialLinkTicket,
  current: PresaleDetailModel | null,
  nowMs: number,
  open: (url: string) => Promise<unknown>,
): Promise<'OPENED' | 'UNAVAILABLE' | 'FAILED'> {
  const latest = officialLinkTicket(current, nowMs);
  if (!latest || latest.campaignId !== ticket.campaignId || latest.url !== ticket.url)
    return 'UNAVAILABLE';
  try {
    await open(latest.url);
    return 'OPENED';
  } catch {
    return 'FAILED';
  }
}
export function presaleRouteDescriptor(input: {
  rawId: unknown;
  core: boolean;
  authenticated: boolean;
  enabled: boolean;
  sessionVersion: number;
}) {
  if (input.core) return { kind: 'CORE_BLOCKED' } as const;
  if (!input.authenticated) return { kind: 'AUTH_REQUIRED' } as const;
  if (
    typeof input.rawId !== 'string' ||
    !/^[1-9]\d*$/.test(input.rawId) ||
    !Number.isSafeInteger(Number(input.rawId)) ||
    !Number.isSafeInteger(input.sessionVersion) ||
    input.sessionVersion < 0
  )
    return { kind: 'INVALID' } as const;
  if (!input.enabled) return { kind: 'INACTIVE' } as const;
  return {
    kind: 'REQUEST',
    campaignId: Number(input.rawId),
    queryKey: ['advertising', 'presale-detail', input.sessionVersion, Number(input.rawId)],
  } as const;
}
function assertNotAborted(signal?: AbortSignal) {
  if (signal?.aborted) {
    const error = new Error('분양 상세 조회가 취소되었습니다.');
    error.name = 'AbortError';
    throw error;
  }
}
export async function fetchPresaleDetailStatus(
  campaignId: number,
  transport: PresaleFeedTransport,
  sessionVersion: number,
  signal?: AbortSignal,
): Promise<'UNAVAILABLE'> {
  assertNotAborted(signal);
  if (
    !Number.isSafeInteger(campaignId) ||
    campaignId < 1 ||
    !Number.isSafeInteger(sessionVersion) ||
    sessionVersion < 0
  )
    throw new Error('광고 번호를 확인해 주세요.');
  const response = await transport(
    '/api/v1/advertising/presale-campaigns/' + campaignId,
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
  const body: unknown = await response.json().catch(() => null);
  assertNotAborted(signal);
  const e =
    body && typeof body === 'object' && !Array.isArray(body)
      ? (body as Record<string, unknown>)
      : null;
  if (
    response.status === 404 &&
    e?.success === false &&
    e.code === 'CAMPAIGN_NOT_FOUND' &&
    e.data == null
  )
    return 'UNAVAILABLE';
  throw new Error('분양 상세 응답을 확인하지 못했습니다.');
}

export interface PresaleContentPhoto {
  id: string;
  contentPath: string;
  contentType: 'image/jpeg' | 'image/png' | 'image/webp';
  width: number;
  height: number;
}
export type PresaleDetailResult =
  | { mode: 'UNAVAILABLE' }
  | {
      mode: 'LIVE';
      asOf: string;
      requestStartedAt: number;
      revision: number;
      item: PresaleDetailModel;
      photoRevision: number;
      photos: readonly PresaleContentPhoto[];
    };
const record = (v: unknown): Record<string, unknown> | null =>
  v !== null && typeof v === 'object' && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
const positive = (v: unknown): v is number => Number.isSafeInteger(v) && (v as number) > 0;
const instant = (v: unknown): v is string =>
  typeof v === 'string' && /^\d{4}-\d{2}-\d{2}T/.test(v) && Number.isFinite(Date.parse(v));
const uuid = (v: unknown): v is string =>
  typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(v);
function detailFailure(): never {
  throw new Error('분양 상세 응답을 확인하지 못했습니다.');
}

/** Only the public detail contract reaches Query cache, never admin entities or image credentials. */
export async function fetchPresaleDetail(
  campaignId: number,
  transport: PresaleFeedTransport,
  sessionVersion: number,
  signal?: AbortSignal,
  clock: () => number = Date.now,
): Promise<PresaleDetailResult> {
  assertNotAborted(signal);
  if (!positive(campaignId) || !Number.isSafeInteger(sessionVersion) || sessionVersion < 0)
    detailFailure();
  const started = clock();
  if (!Number.isFinite(started)) detailFailure();
  const response = await transport(
    `/api/v1/advertising/presale-campaigns/${campaignId}`,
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
  const body = record(await response.json().catch(() => null));
  assertNotAborted(signal);
  if (
    response.status === 404 &&
    body?.success === false &&
    body.code === 'CAMPAIGN_NOT_FOUND' &&
    body.data == null
  )
    return { mode: 'UNAVAILABLE' };
  const d = record(body?.data),
    a = record(d?.advertisement),
    p = record(d?.presale),
    loc = record(a?.location);
  if (
    !response.ok ||
    body?.success !== true ||
    body.code !== 'CAMPAIGN_DETAIL_SUCCESS' ||
    !d ||
    !a ||
    !p ||
    !instant(d.asOf) ||
    a.campaignId !== campaignId ||
    p.campaignId !== campaignId ||
    a.id !== `presale-${campaignId}` ||
    !positive(a.revision) ||
    a.category !== 'PRESALE' ||
    (a.campaignType !== 'PRESALE' && a.campaignType !== 'UNSOLD') ||
    a.status !== 'APPROVED' ||
    a.businessActive !== true ||
    !instant(a.startsAt) ||
    !instant(a.endsAt) ||
    !Array.isArray(a.regionCodes) ||
    a.regionCodes.length === 0 ||
    !a.regionCodes.every((v) => typeof v === 'string' && SEOUL.has(v)) ||
    !Array.isArray(a.placements) ||
    a.placements.length === 0 ||
    !a.placements.every((v) => v === 'map' || v === 'list') ||
    !loc ||
    typeof loc.longitude !== 'number' ||
    !Number.isFinite(loc.longitude) ||
    Math.abs(loc.longitude) > 180 ||
    typeof loc.latitude !== 'number' ||
    !Number.isFinite(loc.latitude) ||
    Math.abs(loc.latitude) > 90 ||
    !text(a.title, 200) ||
    !text(a.description, 2000) ||
    !Array.isArray(d.photos) ||
    d.photos.length > 20 ||
    !Number.isSafeInteger(d.photoRevision) ||
    (d.photoRevision as number) < 0
  )
    detailFailure();
  const photos: PresaleContentPhoto[] = [],
    ids = new Set<string>();
  for (const raw of d.photos) {
    const photo = record(raw);
    if (
      !photo ||
      !uuid(photo.id) ||
      ids.has(photo.id) ||
      photo.contentPath !==
        `/api/v1/advertising/presale-campaigns/${campaignId}/photos/${photo.id}/content` ||
      !['image/jpeg', 'image/png', 'image/webp'].includes(photo.contentType as string) ||
      !positive(photo.width) ||
      !positive(photo.height)
    )
      detailFailure();
    ids.add(photo.id);
    photos.push({
      id: photo.id,
      contentPath: photo.contentPath as string,
      contentType: photo.contentType as PresaleContentPhoto['contentType'],
      width: photo.width,
      height: photo.height,
    });
  }
  if (
    d.representativePhotoId !== null &&
    (!uuid(d.representativePhotoId) || !ids.has(d.representativePhotoId))
  )
    detailFailure();
  const item = buildPresaleDetail(
    {
      id: a.id,
      category: 'PRESALE',
      advertiserName: text(a.advertiserName, 200) ?? '',
      title: text(a.title, 200)!,
      description: text(a.description, 2000)!,
      actionLabel: text(a.actionLabel, 100) ?? '분양 정보 보기',
      placements: a.placements as ('map' | 'list')[],
      status: a.status,
      businessActive: true,
      startsAt: a.startsAt,
      endsAt: a.endsAt,
      regionCodes: a.regionCodes,
      presale: p as unknown as PresaleDetailData,
      photos: [],
      representativePhotoId: d.representativePhotoId,
    } as SponsoredContent,
    Date.parse(d.asOf),
  );
  if (!presaleAvailable(item, Date.parse(d.asOf))) detailFailure();
  return {
    mode: 'LIVE',
    asOf: d.asOf,
    requestStartedAt: started,
    revision: a.revision,
    item: item!,
    photoRevision: d.photoRevision as number,
    photos,
  };
}

export function currentPresaleDetail(
  data: PresaleDetailResult | undefined,
  active: boolean,
  error: boolean,
  now: number,
) {
  if (
    !active ||
    error ||
    data?.mode !== 'LIVE' ||
    !Number.isFinite(now) ||
    now < data.requestStartedAt ||
    now - data.requestStartedAt >= 30_000
  )
    return null;
  const serverNow = Date.parse(data.asOf) + now - data.requestStartedAt;
  return presaleAvailable(data.item, serverNow) ? { ...data, serverNow } : null;
}
