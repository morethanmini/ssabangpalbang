export const LOCATION_NOTICE_VERSION = 'gps-location-v1';

export interface ConsentRecord {
  state: 'NONE' | 'AGREED' | 'WITHDRAWN';
  noticeVersion: string | null;
  decidedAt: string | null;
}

export interface ConsentSnapshot extends ConsentRecord {
  owner: string | null;
  loaded: boolean;
  pendingWithdrawal: boolean;
}

interface Dependencies {
  session: () => string | null;
  request: (method: 'GET' | 'PUT' | 'DELETE', session: string) => Promise<ConsentRecord>;
  readPending: (session: string) => Promise<boolean>;
  writePending: (session: string, pending: boolean) => Promise<void>;
  confirm: () => Promise<boolean>;
}

/** OS 권한과 별개인 서비스 동의. 실패·세션 교체·늦은 응답은 위치 이용을 허용하지 않는다. */
export function createLocationConsentController(deps: Dependencies) {
  const empty = (): ConsentSnapshot => ({
    state: 'NONE',
    noticeVersion: null,
    decidedAt: null,
    owner: null,
    loaded: false,
    pendingWithdrawal: false,
  });
  let snapshot: ConsentSnapshot = empty();
  let generation = 0;
  let loading: Promise<void> | null = null;
  let agreeing: Promise<boolean> | null = null;
  let mutationQueue: Promise<void> = Promise.resolve();
  const mutate = (method: 'PUT' | 'DELETE', owner: string) => {
    const result = mutationQueue.then(() => deps.request(method, owner));
    mutationQueue = result.then(
      () => undefined,
      () => undefined,
    );
    return result;
  };
  const listeners = new Set<() => void>();
  const publish = (next: ConsentSnapshot) => {
    if (
      Object.keys(next).every(
        (key) => snapshot[key as keyof ConsentSnapshot] === next[key as keyof ConsentSnapshot],
      )
    )
      return;
    snapshot = next;
    listeners.forEach((listener) => listener());
  };
  const reset = () => {
    generation++;
    loading = null;
    agreeing = null;
    publish({ ...empty(), owner: deps.session() });
  };
  const current = (owner: string | null, epoch: number) =>
    owner !== null && owner === deps.session() && epoch === generation;
  const allowed = () =>
    snapshot.owner === deps.session() &&
    snapshot.owner !== null &&
    snapshot.loaded &&
    !snapshot.pendingWithdrawal &&
    snapshot.state === 'AGREED' &&
    snapshot.noticeVersion === LOCATION_NOTICE_VERSION;

  async function load(force = false): Promise<void> {
    if (snapshot.owner !== deps.session()) reset();
    if (snapshot.loaded && !force) return;
    if (loading) return loading;
    const owner = deps.session(),
      epoch = generation;
    if (owner === null) return;
    const task = (async () => {
      const pending = await deps.readPending(owner);
      if (!current(owner, epoch)) return;
      if (pending || snapshot.pendingWithdrawal) {
        publish({ ...snapshot, owner, loaded: true, state: 'WITHDRAWN', pendingWithdrawal: true });
        return;
      }
      let record: ConsentRecord;
      try {
        record = await deps.request('GET', owner);
      } catch (error) {
        if (current(owner, epoch)) publish({ ...snapshot, loaded: false });
        throw error;
      }
      if (current(owner, epoch))
        publish({ ...record, owner, loaded: true, pendingWithdrawal: false });
    })();
    loading = task;
    try {
      await task;
    } finally {
      if (loading === task) loading = null;
    }
  }

  async function ensure(): Promise<boolean> {
    await load();
    if (allowed()) return true;
    if (
      snapshot.pendingWithdrawal ||
      deps.session() === null ||
      !snapshot.loaded ||
      snapshot.owner !== deps.session()
    )
      return false;
    if (agreeing) return agreeing;
    const owner = deps.session(),
      epoch = generation;
    const task = (async () => {
      if (!(await deps.confirm()) || !current(owner, epoch)) return false;
      const record = await mutate('PUT', owner!);
      if (!current(owner, epoch)) return false;
      publish({ ...record, owner, loaded: true, pendingWithdrawal: false });
      return allowed();
    })();
    agreeing = task;
    try {
      return await task;
    } finally {
      if (agreeing === task) agreeing = null;
    }
  }

  async function withdraw(): Promise<void> {
    const owner = deps.session();
    if (owner === null) return;
    generation++;
    const epoch = generation;
    loading = null;
    agreeing = null;
    // 서버 응답보다 먼저 측위·구독을 끊는다. 실패한 철회는 앱 재시작 뒤에도 차단한다.
    publish({ ...snapshot, owner, loaded: true, state: 'WITHDRAWN', pendingWithdrawal: true });
    await deps.writePending(owner, true);
    // 진행 중 PUT보다 DELETE를 나중에 보내 서버에도 최종 철회가 남게 한다.
    const record = await mutate('DELETE', owner);
    if (!current(owner, epoch)) return;
    if (record.state === 'AGREED')
      throw Error('철회 결과를 확인하지 못했어요. 다시 시도해 주세요.');
    await deps.writePending(owner, false);
    if (current(owner, epoch))
      publish({ ...record, owner, loaded: true, pendingWithdrawal: false });
  }

  return {
    getSnapshot: () => snapshot,
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    allowed,
    load,
    ensure,
    withdraw,
    reset,
  };
}
