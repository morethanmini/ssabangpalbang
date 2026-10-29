import type { PresaleFeed, LivePresaleFeed } from './presaleFeed';

type Storage = {
  getItem(key: string): Promise<string | null>;
  setItem(key: string, value: string): Promise<void>;
};
// 인증 세션 교체/재마운트 후에도 같은 계정 키의 읽기-수정-쓰기는 하나의 순서를 따른다.
const storageQueues = new WeakMap<Storage, Map<string, Promise<unknown>>>();
type Snapshot = {
  ready: boolean;
  hiddenIds: readonly string[];
  shownAt: Readonly<Record<string, number>>;
  activeIds: readonly string[];
};
const validId = (v: unknown): v is string =>
  typeof v === 'string' &&
  /^presale-[1-9]\d{0,15}$/.test(v) &&
  Number.isSafeInteger(Number(v.slice(8)));
function parse(raw: string | null): Pick<Snapshot, 'hiddenIds' | 'shownAt'> {
  if (raw === null) return { hiddenIds: [], shownAt: {} };
  const data: unknown = JSON.parse(raw);
  if (!data || typeof data !== 'object') throw new Error('invalid storage');
  const { hiddenIds, shownAt } = data as Record<string, unknown>;
  if (
    !Array.isArray(hiddenIds) ||
    !hiddenIds.every(validId) ||
    !shownAt ||
    typeof shownAt !== 'object' ||
    Array.isArray(shownAt)
  )
    throw new Error('invalid storage');
  const history: Record<string, number> = {};
  for (const [id, time] of Object.entries(shownAt)) {
    if (!validId(id) || typeof time !== 'number' || !Number.isFinite(time) || time < 0)
      throw new Error('invalid storage');
    history[id] = time;
  }
  return { hiddenIds: [...new Set(hiddenIds)], shownAt: history };
}

/** 기기 내 표시 제어. 과금 실적이 아니며 계정별 키에는 광고 ID/시각만 저장한다. */
export function createPresaleSession(storage: Storage, key: string) {
  let snapshot: Snapshot = { ready: false, hiddenIds: [], shownAt: {}, activeIds: [] };
  let generation = 0;
  let queues = storageQueues.get(storage);
  if (!queues) {
    queues = new Map();
    storageQueues.set(storage, queues);
  }
  const sharedQueues = queues;
  const listeners = new Set<() => void>();
  const publish = (next: Snapshot) => {
    snapshot = next;
    listeners.forEach((fn) => fn());
  };
  const enqueue = (operation: () => Promise<void>) => {
    const next = (sharedQueues.get(key) ?? Promise.resolve()).then(operation);
    sharedQueues.set(
      key,
      next.catch(() => {}),
    );
    return next;
  };
  const readLatest = async () => {
    try {
      const latest = parse(await storage.getItem(key));
      publish({
        ...snapshot,
        ...latest,
        activeIds: snapshot.activeIds.filter((id) => !latest.hiddenIds.includes(id)),
      });
    } catch {
      publish({ ...snapshot, ready: false, activeIds: [] });
      throw new Error('광고 표시 설정을 읽지 못했습니다.');
    }
  };
  const save = async (hiddenIds: readonly string[], shownAt: Readonly<Record<string, number>>) => {
    try {
      await storage.setItem(key, JSON.stringify({ hiddenIds, shownAt }));
    } catch {
      publish({ ...snapshot, ready: false, activeIds: [] });
      throw new Error('광고 표시 설정을 저장하지 못했습니다.');
    }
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
        try {
          const value = parse(await storage.getItem(key));
          publish({ ...value, ready: true, activeIds: [] });
        } catch {
          publish({ ...snapshot, ready: false, activeIds: [] });
        }
      }),
    hide: (id: string) =>
      enqueue(async () => {
        if (!snapshot.ready || !validId(id))
          throw new Error('광고 표시 설정을 확인하지 못했습니다.');
        await readLatest();
        const hiddenIds = [...new Set([...snapshot.hiddenIds, id])];
        await save(hiddenIds, snapshot.shownAt);
        publish({ ...snapshot, hiddenIds, activeIds: snapshot.activeIds.filter((v) => v !== id) });
      }),
    present: (ids: readonly string[], now: number) => {
      const ownGeneration = generation;
      return enqueue(async () => {
        if (!snapshot.ready || !ids.every(validId) || !Number.isFinite(now) || now < 0)
          throw new Error('광고 표시 설정을 확인하지 못했습니다.');
        await readLatest();
        const activeIds = [...new Set(ids)].filter((id) => !snapshot.hiddenIds.includes(id));
        const shownAt = { ...snapshot.shownAt };
        for (const id of activeIds) if (!snapshot.activeIds.includes(id)) shownAt[id] = now;
        if (JSON.stringify(shownAt) !== JSON.stringify(snapshot.shownAt))
          await save(snapshot.hiddenIds, shownAt);
        publish({ ...snapshot, shownAt, activeIds: ownGeneration === generation ? activeIds : [] });
      });
    },
    pause: () => {
      generation++;
      publish({ ...snapshot, activeIds: [] });
    },
  };
}

/** 재노출 시간은 기기 기준, 캠페인 기간은 서버 기준. 시계 차이를 섞지 않는다. */
export function presalePresentationHistory(
  snapshot: Snapshot,
  localNow: number,
  serverNow: number,
): Record<string, number> {
  const result: Record<string, number> = {};
  for (const [id, time] of Object.entries(snapshot.shownAt)) {
    if (!snapshot.activeIds.includes(id)) result[id] = serverNow - (localNow - time);
  }
  return result;
}

export function currentPresaleFeed(
  data: PresaleFeed | undefined,
  active: boolean,
  error: boolean,
  now: number,
): (LivePresaleFeed & { now: number }) | null {
  if (
    !active ||
    error ||
    data?.mode !== 'LIVE' ||
    !Number.isFinite(now) ||
    now < data.requestStartedAt ||
    now - data.requestStartedAt > 30_000
  )
    return null;
  return { ...data, now: Date.parse(data.asOf) + now - data.requestStartedAt };
}

export function presaleCampaignRoute(ad: { id: string }) {
  return validId(ad.id)
    ? { pathname: '/presale/[id]' as const, params: { id: ad.id.slice(8) } }
    : null;
}
