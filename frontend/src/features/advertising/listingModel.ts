import type { AdBounds, SponsoredContent } from './adModel';
import { normalizeAdPhotos } from './adPhotos';

export type ListingTradeType = 'SALE' | 'JEONSE' | 'MONTHLY_RENT';
export interface ListingFilterValues {
  tradeType?: ListingTradeType;
  minSaleWon?: string;
  maxSaleWon?: string;
  minDepositWon?: string;
  maxDepositWon?: string;
  minMonthlyRentWon?: string;
  maxMonthlyRentWon?: string;
  minAreaM2?: string;
  maxAreaM2?: string;
}
export type ListingFilterInput = Partial<Record<keyof ListingFilterValues, unknown>>;
export type ListingContext =
  | { placement: 'MAP' | 'LIST'; bounds: AdBounds }
  | { placement: 'DETAIL'; apartmentId: number }
  | { placement: 'FAVORITES' };
export interface ListingCardModel {
  listingId: number;
  apartmentId: number;
  apartmentName: string;
  title: string;
  officeName: string;
  priceType: 'ASKING';
  tradeType: ListingTradeType;
  price: { saleWon?: string; depositWon?: string; monthlyRentWon?: string };
  exclusiveArea: string;
  floorDescription: string;
  moveInDescription: string;
  confirmedOn: string;
  imageUri?: string;
  /** Public apartment point for viewport matching, never the device position. */
  location?: { longitude: number; latitude: number };
}
export const LISTING_FILTER_KEYS = [
  'tradeType',
  'minSaleWon',
  'maxSaleWon',
  'minDepositWon',
  'maxDepositWon',
  'minMonthlyRentWon',
  'maxMonthlyRentWon',
  'minAreaM2',
  'maxAreaM2',
] as const;
const moneyKeys = [
  'minSaleWon',
  'maxSaleWon',
  'minDepositWon',
  'maxDepositWon',
  'minMonthlyRentWon',
  'maxMonthlyRentWon',
] as const;
const areaKeys = ['minAreaM2', 'maxAreaM2'] as const;
function object(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}
function keys(value: Record<string, unknown>, allowed: readonly string[]) {
  return Object.keys(value).every((key) => allowed.includes(key));
}
function absent(value: unknown) {
  return value === undefined || value === null || value === '';
}
function money(value: unknown): string | null {
  return typeof value === 'string' && /^(0|[1-9][0-9]{0,17})$/.test(value) ? value : null;
}
function area(value: unknown): string | null {
  if (typeof value !== 'string' || !/^(0|[1-9][0-9]{0,9})(\.[0-9]{1,2})?$/.test(value)) return null;
  const [whole = '0', rawFraction = ''] = value.split('.');
  const fraction = rawFraction.replace(/0+$/, '');
  if (
    BigInt(whole + rawFraction.padEnd(2, '0')) === 0n ||
    (whole !== '0' && whole.length + fraction.length > 10)
  )
    return null;
  return whole + (fraction ? '.' + fraction : '');
}
function scaledArea(value: string) {
  const [whole, fraction = ''] = value.split('.');
  return BigInt(whole + fraction.padEnd(2, '0'));
}
export function normalizeListingFilters(input: ListingFilterInput): ListingFilterValues | null {
  const raw = object(input);
  if (!raw || !keys(raw, LISTING_FILTER_KEYS)) return null;
  const result: ListingFilterValues = {};
  if (!absent(raw.tradeType)) {
    if (raw.tradeType !== 'SALE' && raw.tradeType !== 'JEONSE' && raw.tradeType !== 'MONTHLY_RENT')
      return null;
    result.tradeType = raw.tradeType;
  }
  for (const key of moneyKeys) {
    if (!absent(raw[key])) {
      const n = money(raw[key]);
      if (n === null) return null;
      result[key] = n;
    }
  }
  for (const key of areaKeys) {
    if (!absent(raw[key])) {
      const n = area(raw[key]);
      if (n === null) return null;
      result[key] = n;
    }
  }
  if (
    (result.minSaleWon !== undefined || result.maxSaleWon !== undefined) &&
    result.tradeType !== 'SALE'
  )
    return null;
  if (
    (result.minDepositWon !== undefined || result.maxDepositWon !== undefined) &&
    result.tradeType !== 'JEONSE' &&
    result.tradeType !== 'MONTHLY_RENT'
  )
    return null;
  if (
    (result.minMonthlyRentWon !== undefined || result.maxMonthlyRentWon !== undefined) &&
    result.tradeType !== 'MONTHLY_RENT'
  )
    return null;
  for (const [low, high] of [
    ['minSaleWon', 'maxSaleWon'],
    ['minDepositWon', 'maxDepositWon'],
    ['minMonthlyRentWon', 'maxMonthlyRentWon'],
  ] as const) {
    if (
      result[low] !== undefined &&
      result[high] !== undefined &&
      BigInt(result[low]) > BigInt(result[high])
    )
      return null;
  }
  if (
    result.minAreaM2 !== undefined &&
    result.maxAreaM2 !== undefined &&
    scaledArea(result.minAreaM2) > scaledArea(result.maxAreaM2)
  )
    return null;
  return result;
}
export function changeListingTradeType(
  value: ListingFilterValues,
  next: ListingTradeType | undefined,
): ListingFilterValues {
  const current = normalizeListingFilters(value) ?? {};
  if (current.tradeType === next) return current;
  return {
    ...(next ? { tradeType: next } : {}),
    ...(current.minAreaM2 ? { minAreaM2: current.minAreaM2 } : {}),
    ...(current.maxAreaM2 ? { maxAreaM2: current.maxAreaM2 } : {}),
  };
}
export function normalizeListingContext(input: unknown): ListingContext | null {
  const raw = object(input);
  if (!raw) return null;
  if (raw.placement === 'FAVORITES')
    return keys(raw, ['placement']) ? { placement: 'FAVORITES' } : null;
  if (raw.placement === 'DETAIL')
    return keys(raw, ['placement', 'apartmentId']) &&
      Number.isSafeInteger(raw.apartmentId) &&
      (raw.apartmentId as number) > 0
      ? { placement: 'DETAIL', apartmentId: raw.apartmentId as number }
      : null;
  if ((raw.placement !== 'MAP' && raw.placement !== 'LIST') || !keys(raw, ['placement', 'bounds']))
    return null;
  const b = object(raw.bounds);
  if (
    !b ||
    !keys(b, ['ne', 'sw']) ||
    !Array.isArray(b.ne) ||
    !Array.isArray(b.sw) ||
    b.ne.length !== 2 ||
    b.sw.length !== 2
  )
    return null;
  const [east, north] = b.ne,
    [west, south] = b.sw;
  if (
    ![east, north, west, south].every((n) => typeof n === 'number' && Number.isFinite(n)) ||
    west < -180 ||
    east > 180 ||
    south < -90 ||
    north > 90 ||
    west >= east ||
    south >= north
  )
    return null;
  return { placement: raw.placement, bounds: { ne: [east, north], sw: [west, south] } };
}
function text(value: unknown, max: number) {
  return (
    typeof value === 'string' &&
    value.trim().length > 0 &&
    value.length <= max &&
    !/[\u0000-\u001f\u007f]/.test(value)
  );
}
export function normalizeListingCard(input: unknown): ListingCardModel | null {
  const r = object(input);
  if (
    !r ||
    !keys(r, [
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
      'imageUri',
      'location',
    ]) ||
    !Number.isSafeInteger(r.listingId) ||
    (r.listingId as number) < 1 ||
    !Number.isSafeInteger(r.apartmentId) ||
    (r.apartmentId as number) < 1 ||
    r.priceType !== 'ASKING' ||
    !text(r.apartmentName, 150) ||
    !text(r.title, 150) ||
    !text(r.officeName, 150) ||
    !text(r.floorDescription, 50) ||
    !text(r.moveInDescription, 200)
  )
    return null;
  const p = object(r.price);
  const a = area(r.exclusiveArea);
  if (
    !p ||
    !keys(p, ['saleWon', 'depositWon', 'monthlyRentWon']) ||
    a === null ||
    typeof r.confirmedOn !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}$/.test(r.confirmedOn)
  )
    return null;
  const date = new Date(r.confirmedOn + 'T00:00:00Z');
  if (!Number.isFinite(date.getTime()) || date.toISOString().slice(0, 10) !== r.confirmedOn)
    return null;
  const price: ListingCardModel['price'] = {};
  for (const key of ['saleWon', 'depositWon', 'monthlyRentWon'] as const) {
    if (p[key] !== undefined && p[key] !== null) {
      const n = money(p[key]);
      if (n === null) return null;
      price[key] = n;
    }
  }
  if (r.tradeType === 'SALE') {
    if (
      price.saleWon === undefined ||
      BigInt(price.saleWon) <= 0n ||
      price.depositWon !== undefined ||
      price.monthlyRentWon !== undefined
    )
      return null;
  } else if (r.tradeType === 'JEONSE') {
    if (
      price.depositWon === undefined ||
      BigInt(price.depositWon) <= 0n ||
      price.saleWon !== undefined ||
      price.monthlyRentWon !== undefined
    )
      return null;
  } else if (r.tradeType === 'MONTHLY_RENT') {
    if (
      price.depositWon === undefined ||
      price.monthlyRentWon === undefined ||
      BigInt(price.monthlyRentWon) <= 0n ||
      price.saleWon !== undefined
    )
      return null;
  } else return null;
  let location: ListingCardModel['location'];
  if (r.location !== undefined) {
    const point = object(r.location);
    if (
      !point ||
      !keys(point, ['longitude', 'latitude']) ||
      typeof point.longitude !== 'number' ||
      typeof point.latitude !== 'number' ||
      !Number.isFinite(point.longitude) ||
      !Number.isFinite(point.latitude) ||
      Math.abs(point.longitude) > 180 ||
      Math.abs(point.latitude) > 90
    )
      return null;
    location = { longitude: point.longitude, latitude: point.latitude };
  }
  let imageUri: string | undefined;
  if (r.imageUri !== undefined) {
    try {
      const u = new URL(r.imageUri as string);
      if (u.protocol !== 'https:' || u.username || u.password) return null;
      imageUri = u.href;
    } catch {
      return null;
    }
  }
  return {
    listingId: r.listingId as number,
    apartmentId: r.apartmentId as number,
    apartmentName: r.apartmentName as string,
    title: r.title as string,
    officeName: r.officeName as string,
    priceType: 'ASKING',
    tradeType: r.tradeType,
    price,
    exclusiveArea: a,
    floorDescription: r.floorDescription as string,
    moveInDescription: r.moveInDescription as string,
    confirmedOn: r.confirmedOn,
    ...(location ? { location } : {}),
    ...(imageUri ? { imageUri } : {}),
  };
}
export function filterListingModels(
  items: readonly ListingCardModel[],
  context: ListingContext,
  filters: ListingFilterValues,
  hiddenIds: readonly string[],
): ListingCardModel[] {
  const c = normalizeListingContext(context),
    f = normalizeListingFilters(filters);
  if (!c || c.placement !== 'DETAIL' || !f) return [];
  const seen = new Set<number>(),
    result: ListingCardModel[] = [];
  for (const raw of items) {
    const item = normalizeListingCard(raw);
    if (!item || seen.has(item.listingId) || hiddenIds.includes('listing-' + item.listingId))
      continue;
    if (c.apartmentId !== item.apartmentId) continue;
    if (f.tradeType && item.tradeType !== f.tradeType) continue;
    let matches = true;
    for (const [key, low, high] of [
      ['saleWon', 'minSaleWon', 'maxSaleWon'],
      ['depositWon', 'minDepositWon', 'maxDepositWon'],
      ['monthlyRentWon', 'minMonthlyRentWon', 'maxMonthlyRentWon'],
    ] as const) {
      if (f[low] !== undefined || f[high] !== undefined) {
        const n = item.price[key];
        if (
          n === undefined ||
          (f[low] !== undefined && BigInt(n) < BigInt(f[low])) ||
          (f[high] !== undefined && BigInt(n) > BigInt(f[high]))
        )
          matches = false;
      }
    }
    if (
      (f.minAreaM2 !== undefined && scaledArea(item.exclusiveArea) < scaledArea(f.minAreaM2)) ||
      (f.maxAreaM2 !== undefined && scaledArea(item.exclusiveArea) > scaledArea(f.maxAreaM2))
    )
      matches = false;
    if (matches) {
      seen.add(item.listingId);
      result.push(item);
    }
  }
  return result;
}
function grouped(n: bigint) {
  return n.toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',');
}
function won(raw: string) {
  const n = BigInt(raw);
  if (n < 10000n) return grouped(n) + '원';
  const large = n / 100000000n,
    medium = (n % 100000000n) / 10000n,
    small = n % 10000n;
  const pieces: string[] = [];
  if (large) pieces.push(grouped(large) + '억');
  if (medium) pieces.push(grouped(medium) + '만');
  if (small) pieces.push(grouped(small));
  return pieces.join(' ') + '원';
}
export function formatListingPrice(item: ListingCardModel): string {
  const row = normalizeListingCard(item);
  if (!row) return '가격 정보 확인 필요';
  if (row.tradeType === 'SALE') return '매매 ' + won(row.price.saleWon!);
  if (row.tradeType === 'JEONSE') return '전세 ' + won(row.price.depositWon!);
  return '월세 ' + won(row.price.depositWon!) + ' / ' + won(row.price.monthlyRentWon!);
}
export function listingNavigationTargets(item: ListingCardModel) {
  const row = normalizeListingCard(item);
  if (!row) return null;
  return {
    listing: { pathname: '/(app)/listing/[id]' as const, params: { id: String(row.listingId) } },
    apartment: {
      pathname: '/(app)/apartment/[id]' as const,
      params: { id: String(row.apartmentId) },
    },
  };
}
export function listingModelsFromSponsored(
  ads: readonly {
    id: string;
    category: string;
    apartmentIds?: readonly number[];
    listing?: unknown;
  }[],
): ListingCardModel[] {
  return ads.flatMap((ad) => {
    const item = normalizeListingCard(ad.listing);
    return ad.category === 'LISTING' &&
      item &&
      ad.id === 'listing-' + item.listingId &&
      ad.apartmentIds?.includes(item.apartmentId)
      ? [item]
      : [];
  });
}

/** Keep shared, already-approved photo presentation outside the strict listing wire DTO. */
export function listingSponsoredCard(
  item: ListingCardModel,
  sponsoredAds: readonly SponsoredContent[] = [],
): Pick<
  SponsoredContent,
  | 'id'
  | 'category'
  | 'advertiserName'
  | 'title'
  | 'description'
  | 'actionLabel'
  | 'imageUri'
  | 'imageSource'
  | 'photos'
  | 'representativePhotoId'
> {
  const source = sponsoredAds.find((ad) => {
    const row = normalizeListingCard(ad.listing);
    return (
      ad.category === 'LISTING' &&
      ad.id === 'listing-' + item.listingId &&
      ad.apartmentIds?.includes(item.apartmentId) &&
      row?.listingId === item.listingId &&
      row.apartmentId === item.apartmentId
    );
  });
  return {
    id: 'listing-' + item.listingId,
    category: 'LISTING',
    advertiserName: item.officeName,
    title: formatListingPrice(item),
    description:
      item.apartmentName +
      ' · ' +
      item.exclusiveArea +
      '㎡\n' +
      item.floorDescription +
      ' · ' +
      item.moveInDescription,
    actionLabel: '매물 자세히 보기',
    imageUri: source?.imageUri ?? item.imageUri,
    imageSource: source?.imageSource,
    photos: source?.photos,
    representativePhotoId: source?.representativePhotoId,
  };
}

export type ListingDetailMedia = Pick<
  SponsoredContent,
  'photos' | 'representativePhotoId' | 'imageUri' | 'imageSource'
>;

function publicListingImage(input: unknown): ListingDetailMedia['imageSource'] {
  if (typeof input === 'number')
    return Number.isSafeInteger(input) && input > 0 ? input : undefined;
  // Metro assets are numeric on device; the existing web harness bundles them as /assets/ paths.
  if (
    typeof input === 'string' &&
    /^\/assets\/[a-zA-Z0-9_./-]+$/.test(input) &&
    !input.includes('..')
  )
    return { uri: input };
  if (!input || typeof input !== 'object' || Array.isArray(input)) return undefined;
  const source = input as Record<string, unknown>;
  if (!keys(source, ['uri', 'width', 'height', 'scale'])) return undefined;
  const photo = normalizeAdPhotos([{ id: 'legacy', url: source.uri }], Date.now())[0];
  return photo ? { uri: photo.url } : undefined;
}

export function buildListingDetailPresentation(
  ad: SponsoredContent,
): { item: ListingCardModel; media: ListingDetailMedia } | null {
  if (!ad) return null;
  const item = listingModelsFromSponsored([ad])[0];
  if (!item) return null;
  const source = listingSponsoredCard(item, [ad]);
  const registered =
    source.photos != null && (!Array.isArray(source.photos) || source.photos.length > 0);
  const media: ListingDetailMedia = {
    photos: normalizeAdPhotos(source.photos, Date.now()),
    representativePhotoId: source.representativePhotoId,
  };
  // A declared photo grant must never fall through to an expired URL in a legacy image field.
  if (!registered) {
    const uri = normalizeAdPhotos([{ id: 'legacy', url: source.imageUri }], Date.now())[0]?.url;
    const imageSource = publicListingImage(source.imageSource);
    if (uri) media.imageUri = uri;
    if (imageSource !== undefined) media.imageSource = imageSource;
  }
  return { item, media };
}
