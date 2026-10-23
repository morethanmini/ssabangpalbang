export type AdPlacement = 'map' | 'list' | 'detail';
export type AdCategory = 'PRESALE' | 'SERVICE' | 'LISTING';
export type AdRegion = { code: string; name: string };
export type AdReportReason = 'MISLEADING' | 'INAPPROPRIATE' | 'WRONG_REGION' | 'OTHER';

export interface SponsoredContent {
  id: string;
  advertiserName: string;
  category: AdCategory;
  title: string;
  description: string;
  actionLabel: string;
  imageUri?: string;
  /** 서버가 검수·사업자·기간 자격을 검사한 결과. 프론트 검사는 추가 방어다. */
  status: 'APPROVED' | 'DRAFT' | 'PAUSED' | 'EXPIRED';
  businessActive: boolean;
  startsAt: string;
  endsAt: string;
  placements: AdPlacement[];
  regionCodes: string[];
}

export interface AdPreferences {
  personalization: boolean;
  region: AdRegion | null;
  hiddenIds: string[];
  personalizationUpdatedAt: string | null;
}

export interface AdExposurePolicy {
  maxCount: number | null;
  minRepeatMs: number | null;
}

/** 운영값 합의 전에는 슬롯을 활성화하지 않는다. 미리보기 값과 운영값을 혼용하지 않는다. */
export const UNRESOLVED_AD_POLICY: AdExposurePolicy = { maxCount: null, minRepeatMs: null };
export const UNRESOLVED_LIST_GAP: number | null = null;

export function defaultAdPreferences(): AdPreferences {
  return { personalization: false, region: null, hiddenIds: [], personalizationUpdatedAt: null };
}

export function parseAdPreferences(raw: string | null): AdPreferences {
  try {
    const parsed = JSON.parse(raw ?? 'null') as Partial<AdPreferences> | null;
    if (!parsed || typeof parsed !== 'object') return defaultAdPreferences();
    const region = parsed.region;
    return {
      personalization: parsed.personalization === true,
      region:
        region &&
        typeof region.code === 'string' &&
        /^11\d{3}$/.test(region.code) &&
        typeof region.name === 'string'
          ? { code: region.code, name: region.name }
          : null,
      hiddenIds: Array.isArray(parsed.hiddenIds)
        ? [
            ...new Set(
              parsed.hiddenIds.filter(
                (id): id is string => typeof id === 'string' && id.length > 0,
              ),
            ),
          ]
        : [],
      personalizationUpdatedAt:
        typeof parsed.personalizationUpdatedAt === 'string' &&
        Number.isFinite(Date.parse(parsed.personalizationUpdatedAt))
          ? parsed.personalizationUpdatedAt
          : null,
    };
  } catch {
    return defaultAdPreferences();
  }
}

/** 좌표·금융조건·비공개 임장 기록을 받을 수 없는 요청 계약. 관심 단지는 명시적 동의 때만. */
export function buildAdTargeting(
  preferences: Pick<AdPreferences, 'personalization' | 'region'>,
  favoriteApartmentIds: number[] = [],
): { regionCode?: string; favoriteApartmentIds?: number[] } {
  return {
    ...(preferences.region ? { regionCode: preferences.region.code } : {}),
    ...(preferences.personalization
      ? {
          favoriteApartmentIds: [
            ...new Set(favoriteApartmentIds.filter((id) => Number.isSafeInteger(id) && id > 0)),
          ],
        }
      : {}),
  };
}

export function selectSponsoredContent(
  candidates: SponsoredContent[],
  context: {
    placement: AdPlacement;
    regionCode?: string;
    hiddenIds: readonly string[];
    shownAt: Readonly<Record<string, number>>;
    now: number;
    policy: AdExposurePolicy | null;
  },
): SponsoredContent[] {
  const { policy, now } = context;
  if (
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
      !ad.businessActive ||
      !ad.id.trim() ||
      !ad.advertiserName.trim() ||
      !ad.placements.includes(context.placement) ||
      !(Date.parse(ad.startsAt) <= now && now < Date.parse(ad.endsAt)) ||
      (ad.regionCodes.length > 0 && !ad.regionCodes.includes(context.regionCode ?? '')) ||
      (lastShown !== undefined && now - lastShown < policy.minRepeatMs)
    )
      continue;
    seen.add(ad.id);
    result.push(ad);
    if (result.length >= (policy.maxCount ?? 0)) break;
  }
  return result;
}

/** 일반 목록은 재정렬하지 않으며 합의된 간격이 있을 때만 사이에 광고를 추가한다. */
export function insertSponsoredRows<T>(
  items: T[],
  ads: SponsoredContent[],
  gap: number | null,
): (T | SponsoredContent)[] {
  if (gap === null || !Number.isSafeInteger(gap) || gap < 1 || ads.length === 0) return items;
  let adIndex = 0;
  return items.flatMap((item, index) => {
    const ad = ads[adIndex];
    if ((index + 1) % gap === 0 && ad) {
      adIndex += 1;
      return [item, ad] as (T | SponsoredContent)[];
    }
    return [item];
  });
}

export interface AdPreferenceStorage {
  getItem: (key: string) => Promise<string | null>;
  setItem: (key: string, value: string) => Promise<void>;
}

/** 계정별 인스턴스. 저장 성공 뒤에만 화면 상태를 바꾸고 연속 변경은 순서대로 처리한다. */
export function createAdPreferencesSession(storage: AdPreferenceStorage, key: string) {
  let snapshot = {
    ready: false,
    saving: false,
    preferences: defaultAdPreferences(),
    error: null as string | null,
  };
  let pending = 0;
  const listeners = new Set<() => void>();
  let queue: Promise<unknown> = Promise.resolve();
  const publish = (next: typeof snapshot) => {
    snapshot = next;
    listeners.forEach((listener) => listener());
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
          const preferences = parseAdPreferences(await storage.getItem(key));
          publish({ ...snapshot, ready: true, preferences, error: null });
        } catch {
          publish({
            ...snapshot,
            ready: false,
            preferences: defaultAdPreferences(),
            error: '광고 설정을 불러오지 못했어요.',
          });
        }
      }),
    update: (change: (current: AdPreferences) => AdPreferences) => {
      pending += 1;
      publish({ ...snapshot, saving: true });
      return enqueue(async () => {
        if (!snapshot.ready) throw new Error('광고 설정을 먼저 불러와 주세요.');
        const next = change(snapshot.preferences);
        // 쓰기 실패 시 기존 선택 유지. 성공하지 않은 동의/숨김을 화면에 반영하지 않는다.
        await storage.setItem(key, JSON.stringify(next));
        publish({ ...snapshot, ready: true, preferences: next, error: null });
      }).finally(() => {
        pending -= 1;
        publish({ ...snapshot, saving: pending > 0 });
      });
    },
  };
}
