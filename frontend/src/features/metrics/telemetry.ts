export type ConsentState = {
  available: boolean;
  consented: boolean;
  hasStoredConsent: boolean;
  version: string | null;
  notice: string | null;
  retentionDays: number | null;
  advertisingEnabled: boolean;
  collecting?: boolean;
};
export const NO_CONSENT: ConsentState = Object.freeze({
  available: false,
  consented: false,
  hasStoredConsent: false,
  version: null,
  notice: null,
  retentionDays: null,
  advertisingEnabled: false,
});
export type AdTarget = {
  kind: 'PRESALE' | 'MOVING' | 'INTERIOR' | 'BROKER_LISTING';
  resourceId: number;
};
export function adTarget(ad: {
  id: string;
  category: string;
  serviceType?: string;
  measurementSource?: string;
}): AdTarget | null {
  if (ad.measurementSource !== 'LIVE') return null;
  const prefix =
    ad.category === 'PRESALE'
      ? 'presale'
      : ad.category === 'LISTING'
        ? 'listing'
        : ad.category === 'SERVICE'
          ? 'partner'
          : null;
  const match = prefix ? new RegExp(`^${prefix}-([1-9]\\d*)$`).exec(ad.id) : null;
  const id = Number(match?.[1]);
  if (!Number.isSafeInteger(id) || id < 1) return null;
  const kind =
    ad.category === 'PRESALE'
      ? 'PRESALE'
      : ad.category === 'LISTING'
        ? 'BROKER_LISTING'
        : ad.serviceType === 'MOVING_PARTNER'
          ? 'MOVING'
          : ad.serviceType === 'INTERIOR_PARTNER'
            ? 'INTERIOR'
            : null;
  return kind ? { kind, resourceId: id } : null;
}
export function visiblePercent(
  rect: { x: number; y: number; width: number; height: number },
  width: number,
  height: number,
): number {
  const { x, y, width: w, height: h } = rect;
  if (![x, y, w, h, width, height].every(Number.isFinite) || w <= 0 || h <= 0) return 0;
  return Math.floor(
    (100 *
      Math.max(0, Math.min(x + w, width) - Math.max(x, 0)) *
      Math.max(0, Math.min(y + h, height) - Math.max(y, 0))) /
      (w * h),
  );
}
type Dependencies = {
  request: (path: string, init: RequestInit) => Promise<Response>;
  id: () => string;
  isCurrent: () => boolean;
  now: () => number;
};
function parseState(value: unknown): ConsentState {
  const v = value as ConsentState | null;
  if (
    !v ||
    typeof v.available !== 'boolean' ||
    typeof v.consented !== 'boolean' ||
    typeof v.hasStoredConsent !== 'boolean' ||
    typeof v.advertisingEnabled !== 'boolean'
  )
    return NO_CONSENT;
  if (
    v.available &&
    (typeof v.version !== 'string' ||
      !v.version.trim() ||
      typeof v.notice !== 'string' ||
      !v.notice.trim() ||
      !Number.isInteger(v.retentionDays) ||
      v.retentionDays! < 1)
  )
    return NO_CONSENT;
  return {
    available: v.available,
    consented: v.available && v.consented,
    hasStoredConsent: v.hasStoredConsent,
    version: v.available ? v.version : null,
    notice: v.available ? v.notice : null,
    retentionDays: v.available ? v.retentionDays : null,
    advertisingEnabled: v.available && v.advertisingEnabled,
  };
}
export function createTelemetrySession(deps: Dependencies) {
  let state = NO_CONSENT,
    alive = true,
    foreground = true,
    validated = false,
    revoking = false,
    epoch = 0;
  const listeners = new Set<() => void>(),
    controllers = new Set<AbortController>();
  const current = () => alive && deps.isCurrent();
  const update = (next: ConsentState) => {
    state = {
      ...next,
      collecting:
        current() && foreground && validated && !revoking && next.available && next.consented,
    };
    listeners.forEach((fn) => fn());
  };
  const abort = () => {
    controllers.forEach((c) => c.abort());
    controllers.clear();
  };
  const allowed = () =>
    current() && foreground && validated && !revoking && state.available && state.consented;
  async function request(path: string, method: string, body?: unknown) {
    if (!current()) throw new Error('Session changed');
    const controller = new AbortController();
    controllers.add(controller);
    try {
      return await deps.request(path, {
        method,
        credentials: 'omit',
        signal: controller.signal,
        cache: 'no-store',
        headers:
          body === undefined
            ? { Accept: 'application/json' }
            : { Accept: 'application/json', 'Content-Type': 'application/json' },
        ...(body === undefined ? {} : { body: JSON.stringify(body) }),
      });
    } finally {
      controllers.delete(controller);
    }
  }
  async function refresh() {
    const revision = ++epoch;
    validated = false;
    try {
      const response = await request('/api/v1/metrics/consent', 'GET');
      const envelope = await response.json();
      if (!current() || revision !== epoch) return;
      if (!response.ok || envelope?.success !== true) throw new Error('Consent unavailable');
      validated = true;
      const next = parseState(envelope.data);
      update(revoking ? { ...next, consented: false } : next);
    } catch {
      if (current() && revision === epoch)
        update(revoking ? { ...state, available: false, consented: false } : NO_CONSENT);
    }
  }
  async function setConsent(granted: boolean) {
    const revision = ++epoch;
    abort();
    if (granted && (!state.available || !state.version || !state.notice))
      throw new Error('Consent unavailable');
    if (!granted) {
      revoking = true;
      update({ ...state, consented: false });
    }
    const response = await request(
      '/api/v1/metrics/consent',
      granted ? 'PUT' : 'DELETE',
      granted ? { version: state.version } : undefined,
    );
    if (!current() || revision !== epoch) return;
    if (!response.ok) throw new Error('Consent update failed');
    revoking = false;
    await refresh();
  }
  async function event(path: string, body: Record<string, unknown>) {
    if (!allowed()) return false;
    const id = deps.id(),
      payload = { eventId: id, ...body };
    for (let attempt = 0; attempt < 2 && allowed(); attempt++) {
      try {
        const response = await request(path, 'POST', payload);
        if (!current()) return false;
        if (response.status === 503) {
          validated = false;
          update({ ...state, consented: false });
          return false;
        }
        if (response.ok) return true;
        if (response.status < 500) return false;
      } catch {
        if (!allowed()) return false;
      }
    }
    return false;
  }
  return {
    refresh,
    setConsent,
    getSnapshot: () => state,
    subscribe: (fn: () => void) => {
      listeners.add(fn);
      return () => listeners.delete(fn);
    },
    setForeground: (active: boolean) => {
      foreground = active;
      validated = false;
      epoch++;
      if (!active) abort();
      update(state);
    },
    general: (type: 'APP_RETURN' | 'REPORT_VIEW') =>
      event('/api/v1/metrics/events', {
        type,
        resourceKind: 'GENERAL',
        placement: type === 'REPORT_VIEW' ? 'REPORT' : 'APP',
      }),
    ad: (
      target: AdTarget,
      type: 'AD_IMPRESSION' | 'AD_CLICK' | 'AD_DETAIL_VIEW',
      placement: 'MAP' | 'LIST' | 'DETAIL',
      visibleMillis = 0,
      percent = 0,
    ) => {
      if (
        !state.advertisingEnabled ||
        !Number.isSafeInteger(target.resourceId) ||
        target.resourceId < 1
      )
        return Promise.resolve(false);
      return event('/api/v1/metrics/ad-events', {
        kind: target.kind,
        resourceId: target.resourceId,
        type,
        placement,
        occurredAt: new Date(deps.now()).toISOString(),
        visibleMillis: Math.max(0, Math.floor(visibleMillis)),
        visiblePercent: Math.max(0, Math.min(100, Math.floor(percent))),
      });
    },
    dispose: () => {
      alive = false;
      epoch++;
      validated = false;
      abort();
      update(NO_CONSENT);
      listeners.clear();
    },
  };
}
export type TelemetrySession = ReturnType<typeof createTelemetrySession>;
let activeSession: TelemetrySession | null = null;
const globalListeners = new Set<() => void>();
let detach: (() => void) | undefined;
export function installTelemetry(session: TelemetrySession | null) {
  detach?.();
  activeSession = session;
  detach = session?.subscribe(() => globalListeners.forEach((fn) => fn()));
  globalListeners.forEach((fn) => fn());
}
export const telemetry = {
  current: () => activeSession,
  getSnapshot: () => activeSession?.getSnapshot() ?? NO_CONSENT,
  subscribe: (fn: () => void) => {
    globalListeners.add(fn);
    return () => globalListeners.delete(fn);
  },
};
