import { normalizeListingCard, type ListingCardModel } from './listingModel';
import type { ListingDetailMedia } from './listingModel';
import type { ListingFeed, ListingFeedTransport } from './listingFeed';

export type PublicListing = ListingCardModel & {
  revision: number;
  status: 'APPROVED';
  businessActive: true;
  validUntil: string | null;
};
export const listingObject = (v: unknown): Record<string, unknown> | null =>
  v !== null && typeof v === 'object' && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
export const listingKeys = (v: Record<string, unknown>, names: readonly string[]) =>
  Object.keys(v).every((k) => names.includes(k));
export function listingInstant(v: unknown): v is string {
  return (
    typeof v === 'string' &&
    /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?Z$/.test(v) &&
    Number.isFinite(Date.parse(v)) &&
    new Date(v).toISOString().slice(0, 19) === v.slice(0, 19)
  );
}
export function readPublicListing(
  input: unknown,
  asOf: string,
  apartmentId?: number,
): PublicListing | null {
  const r = listingObject(input);
  if (
    !r ||
    !listingKeys(r, [
      'listingId',
      'apartmentId',
      'apartmentName',
      'title',
      'officeName',
      'priceType',
      'tradeType',
      'price',
      'exclusiveArea',
      'floorDescription',
      'moveInDescription',
      'confirmedOn',
      'revision',
      'status',
      'businessActive',
      'validUntil',
    ]) ||
    r.status !== 'APPROVED' ||
    r.businessActive !== true ||
    !Number.isSafeInteger(r.revision) ||
    (r.revision as number) < 1 ||
    !(
      r.validUntil === null ||
      (listingInstant(r.validUntil) && Date.parse(r.validUntil) > Date.parse(asOf))
    ) ||
    (apartmentId !== undefined && r.apartmentId !== apartmentId)
  )
    return null;
  const { revision, status, businessActive, validUntil, ...fields } = r;
  const row = normalizeListingCard(fields);
  return row
    ? {
        ...row,
        revision: revision as number,
        status,
        businessActive,
        validUntil: validUntil as string | null,
      }
    : null;
}

export interface ListingPublicPhoto {
  id: string;
  contentPath: string;
  contentType: 'image/jpeg' | 'image/png';
  width: number;
  height: number;
}
export interface LiveListingDetail {
  mode: 'LIVE';
  asOf: string;
  requestStartedAt: number;
  item: PublicListing;
  photoRevision: number;
  representativePhotoId: string | null;
  photos: readonly ListingPublicPhoto[];
}
export type ListingDetailResult = LiveListingDetail | { mode: 'UNAVAILABLE' };
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
function checkAbort(signal?: AbortSignal) {
  if (signal?.aborted) {
    const e = new Error('매물 조회가 취소되었습니다.');
    e.name = 'AbortError';
    throw e;
  }
}
export async function fetchListingDetail(
  listingId: number,
  transport: ListingFeedTransport,
  sessionVersion: number,
  signal?: AbortSignal,
): Promise<ListingDetailResult> {
  const started = Date.now();
  checkAbort(signal);
  if (
    !Number.isSafeInteger(listingId) ||
    listingId < 1 ||
    !Number.isSafeInteger(sessionVersion) ||
    sessionVersion < 0
  )
    throw new Error('매물 번호를 확인해 주세요.');
  const response = await transport(
    `/api/v1/advertising/listings/${listingId}`,
    {
      method: 'GET',
      headers: { Accept: 'application/json' },
      credentials: 'omit',
      cache: 'no-store',
      signal,
    },
    { expectedSessionVersion: sessionVersion },
  );
  checkAbort(signal);
  const envelope = listingObject(await response.json().catch(() => null));
  checkAbort(signal);
  if (
    response.status === 404 &&
    envelope?.success === false &&
    envelope.code === 'LISTING_NOT_FOUND' &&
    envelope.data == null
  )
    return { mode: 'UNAVAILABLE' };
  const d = listingObject(envelope?.data);
  if (
    !response.ok ||
    envelope?.success !== true ||
    envelope.code !== 'LISTING_DETAIL_SUCCESS' ||
    !d ||
    !listingKeys(d, ['asOf', 'item', 'photoRevision', 'representativePhotoId', 'photos']) ||
    !listingInstant(d.asOf) ||
    !Number.isSafeInteger(d.photoRevision) ||
    (d.photoRevision as number) < 0 ||
    !Array.isArray(d.photos) ||
    d.photos.length > 20
  )
    throw new Error('매물 상세 응답을 확인하지 못했습니다.');
  const item = readPublicListing(d.item, d.asOf);
  if (!item || item.listingId !== listingId)
    throw new Error('매물 상세 응답을 확인하지 못했습니다.');
  const photos: ListingPublicPhoto[] = [],
    seen = new Set<string>();
  for (const raw of d.photos) {
    const p = listingObject(raw);
    if (
      !p ||
      !listingKeys(p, ['id', 'contentPath', 'contentType', 'width', 'height']) ||
      typeof p.id !== 'string' ||
      !uuid.test(p.id) ||
      seen.has(p.id) ||
      p.contentPath !== `/api/v1/advertising/listings/${listingId}/photos/${p.id}/content` ||
      (p.contentType !== 'image/jpeg' && p.contentType !== 'image/png') ||
      !Number.isSafeInteger(p.width) ||
      !Number.isSafeInteger(p.height) ||
      (p.width as number) < 1 ||
      (p.height as number) < 1 ||
      (p.width as number) * (p.height as number) > 24_000_000
    )
      throw new Error('매물 사진 응답을 확인하지 못했습니다.');
    seen.add(p.id);
    photos.push({
      id: p.id,
      contentPath: p.contentPath as string,
      contentType: p.contentType,
      width: p.width as number,
      height: p.height as number,
    });
  }
  if (
    photos.length
      ? (d.photoRevision as number) < 1 ||
        typeof d.representativePhotoId !== 'string' ||
        !seen.has(d.representativePhotoId)
      : d.representativePhotoId !== null
  )
    throw new Error('매물 사진 응답을 확인하지 못했습니다.');
  return {
    mode: 'LIVE',
    asOf: d.asOf,
    requestStartedAt: started,
    item,
    photoRevision: d.photoRevision as number,
    representativePhotoId: d.representativePhotoId as string | null,
    photos,
  };
}
function fresh(started: number, now: number) {
  return Number.isFinite(now) && now >= started && now - started <= 30_000;
}
function unexpired(item: PublicListing, asOf: string, started: number, now: number) {
  return item.validUntil === null || Date.parse(item.validUntil) > Date.parse(asOf) + now - started;
}
export function currentListingFeed(
  pages: readonly ListingFeed[] | undefined,
  active: boolean,
  error: boolean,
  now: number,
  apartmentId: number,
) {
  if (!active || error || !pages?.length) return null;
  const items: PublicListing[] = [],
    seen = new Set<number>();
  let last = Infinity;
  for (const p of pages) {
    if (
      p.mode !== 'LIVE' ||
      p.context.placement !== 'DETAIL' ||
      p.context.apartmentId !== apartmentId ||
      !fresh(p.requestStartedAt, now)
    )
      return null;
    for (const item of p.items) {
      if (item.apartmentId !== apartmentId || seen.has(item.listingId) || item.listingId >= last)
        return null;
      seen.add(item.listingId);
      last = item.listingId;
      if (unexpired(item, p.asOf, p.requestStartedAt, now)) items.push(item);
    }
  }
  return { items };
}
export function currentListingDetail(
  value: ListingDetailResult | undefined,
  active: boolean,
  error: boolean,
  now: number,
) {
  return active &&
    !error &&
    value?.mode === 'LIVE' &&
    fresh(value.requestStartedAt, now) &&
    unexpired(value.item, value.asOf, value.requestStartedAt, now)
    ? value
    : null;
}
export function listingCardForDisplay(item: PublicListing): ListingCardModel {
  const {
    revision: _revision,
    status: _status,
    businessActive: _active,
    validUntil: _until,
    ...card
  } = item;
  return card;
}
function publicOrigin(base: string) {
  try {
    const u = new URL(base);
    return u.protocol === 'https:' &&
      u.pathname === '/' &&
      !u.username &&
      !u.password &&
      !u.search &&
      !u.hash &&
      !u.port &&
      u.hostname.includes('.') &&
      !/^[\d.]+$/.test(u.hostname) &&
      !/\.(?:local|localhost|internal)$/.test(u.hostname)
      ? u.origin
      : null;
  } catch {
    return null;
  }
}
export function listingDetailMedia(live: LiveListingDetail, base: string): ListingDetailMedia {
  const origin = publicOrigin(base);
  return {
    representativePhotoId: live.representativePhotoId,
    photos: origin ? live.photos.map((p) => ({ id: p.id, url: origin + p.contentPath })) : [],
  };
}
export function listingPhotoSource(
  url: string,
  live: LiveListingDetail,
  base: string,
  token: string | null,
  active: boolean,
) {
  const origin = publicOrigin(base);
  if (
    !active ||
    !token ||
    /\s/.test(token) ||
    !origin ||
    !live.photos.some((p) => origin + p.contentPath === url)
  )
    return null;
  return { uri: url, headers: { Authorization: `Bearer ${token}` }, cache: 'reload' as const };
}
