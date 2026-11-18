import type { PartnerServiceType } from './partnerFeed';
import type { ListingCardModel } from './listingModel';

export type AdPlacement = 'map' | 'list' | 'detail';
export type AdCategory = 'PRESALE' | 'SERVICE' | 'LISTING';
export type AdReportReason = 'MISLEADING' | 'INAPPROPRIATE' | 'WRONG_REGION' | 'OTHER';
export type AdBounds = { ne: readonly number[]; sw: readonly number[] };
export type AdScreenContext = {
  placement: AdPlacement;
  bounds?: AdBounds | null;
  apartmentId?: number;
  districtCode?: string | null;
};
export interface SponsoredContent {
  measurementSource?: 'LIVE';
  presale?: import('./presaleDetail').PresaleDetailData;
  /** Listing ID/apartment linkage is checked before structured listing UI consumes this. */
  listing?: ListingCardModel;
  id: string;
  advertiserName: string;
  category: AdCategory;
  campaignType?: 'PRESALE' | 'UNSOLD';
  /** SERVICE 카드만 사용. 확인되지 않은 업종은 제휴 필터 결과에 넣지 않는다. */
  serviceType?: PartnerServiceType;
  /** Identified public partner profile; never a business ID inferred from the card ID. */
  partnerProfileId?: number;
  title: string;
  description: string;
  actionLabel: string;
  imageUri?: string;
  photos?: readonly import('./adPhotos').AdPhoto[];
  representativePhotoId?: string | null;
  /** 확인된 광고 소재만. 없으면 실제 사진인 것처럼 장식 이미지를 생성하지 않는다. */
  imageSource?: import('react-native').ImageSourcePropType;
  status: 'APPROVED' | 'DRAFT' | 'PAUSED' | 'EXPIRED';
  businessActive: boolean;
  startsAt: string;
  endsAt: string;
  placements: AdPlacement[];
  /** 서울 전체는 11, 특정 구는 11XXX. 사용자 지역 설정이 아닌 캠페인 자격이다. */
  regionCodes: string[];
  apartmentIds?: number[];
  location?: { longitude: number; latitude: number };
}
export interface AdExposurePolicy {
  maxCount: number | null;
  minRepeatMs: number | null;
}
export const UNRESOLVED_AD_POLICY: AdExposurePolicy = { maxCount: null, minRepeatMs: null };
export const UNRESOLVED_LIST_GAP: number | null = null;

/** 화면의 문맥만 사용한다. 찜 이력, 기기 GPS, 개인화 동의·지역 선택은 받지 않는다. */
export function buildAdContext(input: AdScreenContext): AdScreenContext | null {
  if (input.placement === 'detail') {
    if (
      !Number.isSafeInteger(input.apartmentId) ||
      (input.apartmentId ?? 0) < 1 ||
      !/^11\d{3}$/.test(input.districtCode ?? '')
    )
      return null;
    return {
      placement: 'detail',
      apartmentId: input.apartmentId,
      districtCode: input.districtCode,
    };
  }
  if (input.placement !== 'map' && input.placement !== 'list') return null;
  const b = input.bounds;
  const [east, north] = b?.ne ?? [];
  const [west, south] = b?.sw ?? [];
  if (
    !b ||
    b.ne.length !== 2 ||
    b.sw.length !== 2 ||
    east === undefined ||
    north === undefined ||
    west === undefined ||
    south === undefined ||
    ![...b.ne, ...b.sw].every(Number.isFinite) ||
    east <= west ||
    north <= south ||
    west < -180 ||
    east > 180 ||
    south < -90 ||
    north > 90
  )
    return null;
  return { placement: input.placement, bounds: { ne: [...b.ne], sw: [...b.sw] } };
}
function matchesScreen(ad: SponsoredContent, context: AdScreenContext): boolean {
  const regions = ad.regionCodes.filter((code) => /^11(?:\d{3})?$/.test(code));
  if (regions.length === 0) return false;
  if (context.placement === 'detail') {
    if (!regions.some((code) => context.districtCode?.startsWith(code))) return false;
    if (ad.category === 'LISTING' && !ad.apartmentIds?.includes(context.apartmentId ?? 0))
      return false;
    return !ad.apartmentIds?.length || ad.apartmentIds.includes(context.apartmentId ?? 0);
  }
  // 지도와 그 하단 목록은 분양 광고 전용이다. 소재의 placements로 우회하지 않는다.
  if (ad.category !== 'PRESALE') return false;
  const { bounds: b } = context;
  const point = ad.location;
  return (
    !!b &&
    !!point &&
    Number.isFinite(point.longitude) &&
    Number.isFinite(point.latitude) &&
    point.longitude >= (b.sw[0] ?? Infinity) &&
    point.longitude <= (b.ne[0] ?? -Infinity) &&
    point.latitude >= (b.sw[1] ?? Infinity) &&
    point.latitude <= (b.ne[1] ?? -Infinity)
  );
}
export function selectSponsoredContent(
  candidates: readonly SponsoredContent[],
  context: AdScreenContext & {
    hiddenIds: readonly string[];
    shownAt: Readonly<Record<string, number>>;
    now: number;
    policy: AdExposurePolicy | null;
  },
): SponsoredContent[] {
  const { policy, now } = context;
  const screen = buildAdContext(context);
  if (
    !screen ||
    !policy ||
    !Number.isSafeInteger(policy.maxCount) ||
    (policy.maxCount ?? 0) <= 0 ||
    policy.minRepeatMs === null ||
    !Number.isFinite(policy.minRepeatMs) ||
    policy.minRepeatMs < 0 ||
    !Number.isFinite(now)
  )
    return [];
  const result: SponsoredContent[] = [];
  const seen = new Set<string>();
  for (const ad of candidates) {
    const lastShown = context.shownAt[ad.id];
    if (
      seen.has(ad.id) ||
      context.hiddenIds.includes(ad.id) ||
      ad.status !== 'APPROVED' ||
      (screen.placement !== 'detail' && ad.category !== 'PRESALE') ||
      !ad.businessActive ||
      !ad.id.trim() ||
      !ad.advertiserName.trim() ||
      !ad.placements.includes(screen.placement) ||
      !(Date.parse(ad.startsAt) <= now && now < Date.parse(ad.endsAt)) ||
      !matchesScreen(ad, screen) ||
      (lastShown !== undefined && now - lastShown < policy.minRepeatMs)
    )
      continue;
    seen.add(ad.id);
    result.push(ad);
    if (result.length >= (policy.maxCount ?? 0)) break;
  }
  return result;
}
/** 일반 목록 순서를 보존한다. 미합의 간격이면 광고를 추가하지 않는다. */
export function insertSponsoredRows<T>(
  items: T[],
  ads: SponsoredContent[],
  gap: number | null,
  options?: { headerId?: string; maxCount?: number | null },
): (T | SponsoredContent)[] {
  if (gap === null || !Number.isSafeInteger(gap) || gap < 1 || ads.length === 0) return items;
  let adIndex = 0;
  const max = options?.maxCount;
  const budget =
    max === undefined
      ? ads.length
      : max === null || !Number.isSafeInteger(max)
        ? 0
        : Math.max(0, max - (options?.headerId ? 1 : 0));
  const available = ads.filter((ad) => ad.id !== options?.headerId).slice(0, budget);
  return items.flatMap((item, index) => {
    const ad = available[adIndex];
    if ((index + 1) % gap === 0 && ad) {
      adIndex += 1;
      return [item, ad] as (T | SponsoredContent)[];
    }
    return [item];
  });
}
/** 지도 카메라 프레임마다 React 상태를 갱신하지 않는다. 미연결 소스는 완전히 비활성. */
export function createAdViewportScheduler(commit: (bounds: AdBounds) => void, delayMs = 400) {
  let timer: ReturnType<typeof setTimeout> | null = null;
  const cancel = () => {
    if (timer !== null) clearTimeout(timer);
    timer = null;
  };
  return {
    cancel,
    update: (bounds: AdBounds, enabled: boolean) => {
      cancel();
      if (!enabled) return;
      const next = { ne: [...bounds.ne], sw: [...bounds.sw] };
      timer = setTimeout(() => {
        timer = null;
        commit(next);
      }, delayMs);
    },
  };
}
export function parseAdVisibility(raw: string | null): { hiddenIds: string[] } {
  try {
    const parsed = JSON.parse(raw ?? 'null');
    return {
      hiddenIds: Array.isArray(parsed?.hiddenIds)
        ? ([
            ...new Set(
              parsed.hiddenIds.filter(
                (id: unknown): id is string => typeof id === 'string' && id.trim().length > 0,
              ),
            ),
          ] as string[])
        : [],
    };
  } catch {
    return { hiddenIds: [] };
  }
}
interface AdVisibilityStorage {
  getItem: (key: string) => Promise<string | null>;
  setItem: (key: string, value: string) => Promise<void>;
}
/** 숨김만 저장한다. 저장 성공 전에는 화면에서 제거하지 않으며 계정별 키는 호출부가 정한다. */
export function createAdVisibilitySession(storage: AdVisibilityStorage, key: string) {
  let snapshot = {
    ready: false,
    saving: false,
    hiddenIds: [] as string[],
    error: null as string | null,
  };
  let pending = 0;
  const listeners = new Set<() => void>();
  let queue: Promise<unknown> = Promise.resolve();
  const publish = (next: typeof snapshot) => {
    snapshot = next;
    listeners.forEach((l) => l());
  };
  const enqueue = <T>(run: () => Promise<T>): Promise<T> => {
    const next = queue.then(run, run);
    queue = next.catch(() => undefined);
    return next;
  };
  return {
    getSnapshot: () => snapshot,
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    load: () =>
      enqueue(async () => {
        if (snapshot.ready) return;
        try {
          const value = parseAdVisibility(await storage.getItem(key));
          publish({ ...snapshot, ready: true, hiddenIds: value.hiddenIds, error: null });
        } catch {
          publish({ ...snapshot, ready: false, error: '숨김 정보를 불러오지 못했어요.' });
        }
      }),
    hide: (id: string) => {
      pending += 1;
      publish({ ...snapshot, saving: true });
      return enqueue(async () => {
        if (!snapshot.ready || !id.trim()) throw new Error('숨김 정보를 먼저 확인해 주세요.');
        const next = [...new Set([...snapshot.hiddenIds, id])];
        await storage.setItem(key, JSON.stringify({ hiddenIds: next }));
        publish({ ...snapshot, hiddenIds: next, error: null });
      }).finally(() => {
        pending -= 1;
        publish({ ...snapshot, saving: pending > 0 });
      });
    },
  };
}
