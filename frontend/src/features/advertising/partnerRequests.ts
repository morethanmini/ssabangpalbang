import type { PresaleFeedTransport } from './presaleFeed';
import type { PartnerInquiryKind } from './partnerInquiry';

export type PartnerRequest = {
  id: string;
  businessId: number;
  kind: PartnerInquiryKind;
  resourceId: number;
  lifecycle: 'ACTIVE' | 'WITHDRAWN' | 'CANCELLED' | 'COMPLETED' | 'EXPIRED';
  deliveryStatus: 'NOT_DELIVERED' | 'DELIVERED';
  acceptanceStatus: 'PENDING' | 'ACCEPTED' | 'REJECTED';
  receivedAt: string;
  version: number;
  recipientName: string;
  deletionFollowUp: 'NONE' | 'REQUIRED' | 'REQUESTED' | 'CONFIRMED';
};
type Phase = 'LOADING' | 'READY' | 'WORKING' | 'UNCERTAIN' | 'ERROR' | 'CLOSED';
export type PartnerRequestsSnapshot = {
  phase: Phase;
  items: PartnerRequest[];
  hasMore: boolean;
  message: string | null;
  pendingId: string | null;
};
const object = (v: unknown): Record<string, unknown> | null =>
  v !== null && typeof v === 'object' && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
const uuid = (v: unknown): v is string =>
  typeof v === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
const positive = (v: unknown): v is number => Number.isSafeInteger(v) && (v as number) > 0;
function parse(v: unknown): PartnerRequest {
  const r = object(v);
  if (
    !r ||
    !uuid(r.id) ||
    !positive(r.businessId) ||
    !positive(r.resourceId) ||
    !['MOVING', 'INTERIOR'].includes(r.kind as string) ||
    !['ACTIVE', 'WITHDRAWN', 'CANCELLED', 'COMPLETED', 'EXPIRED'].includes(r.lifecycle as string) ||
    !['NOT_DELIVERED', 'DELIVERED'].includes(r.deliveryStatus as string) ||
    !['PENDING', 'ACCEPTED', 'REJECTED'].includes(r.acceptanceStatus as string) ||
    !['NONE', 'REQUIRED', 'REQUESTED', 'CONFIRMED'].includes(r.deletionFollowUp as string) ||
    !Number.isSafeInteger(r.version) ||
    (r.version as number) < 0 ||
    typeof r.recipientName !== 'string' ||
    !r.recipientName.trim() ||
    r.recipientName.length > 200 ||
    typeof r.receivedAt !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T/.test(r.receivedAt) ||
    !Number.isFinite(Date.parse(r.receivedAt))
  )
    throw Error('Invalid inquiry');
  // Deliberate allow-list: never cache contact, district, date, area, note or arbitrary server fields.
  return {
    id: r.id,
    businessId: r.businessId,
    resourceId: r.resourceId,
    kind: r.kind as PartnerInquiryKind,
    lifecycle: r.lifecycle as PartnerRequest['lifecycle'],
    deliveryStatus: r.deliveryStatus as PartnerRequest['deliveryStatus'],
    acceptanceStatus: r.acceptanceStatus as PartnerRequest['acceptanceStatus'],
    receivedAt: r.receivedAt,
    version: r.version as number,
    recipientName: r.recipientName,
    deletionFollowUp: r.deletionFollowUp as PartnerRequest['deletionFollowUp'],
  };
}
export function partnerRequestStatus(item: PartnerRequest): string {
  if (item.lifecycle === 'WITHDRAWN') return '동의 철회';
  if (item.lifecycle === 'CANCELLED') return '신청 취소';
  if (item.lifecycle === 'COMPLETED') return '상담 종료';
  if (item.lifecycle === 'EXPIRED') return '접수 만료';
  if (item.deliveryStatus === 'DELIVERED' && item.acceptanceStatus === 'REJECTED')
    return '업체 상담 불가';
  if (item.deliveryStatus === 'DELIVERED' && item.acceptanceStatus === 'ACCEPTED')
    return '업체 수락';
  return item.deliveryStatus === 'DELIVERED' ? '업체 전달' : '접수 완료';
}
export function partnerRequestDetail(item: PartnerRequest): string | null {
  if (item.lifecycle !== 'ACTIVE') return null;
  if (item.deliveryStatus !== 'DELIVERED')
    return '업체 전달 전이에요. 연락을 받기까지 시간이 걸릴 수 있어요.';
  if (item.acceptanceStatus === 'REJECTED') return '업체에서 이번 상담을 받기 어렵다고 답했어요.';
  if (item.acceptanceStatus === 'ACCEPTED')
    return '업체가 상담 요청을 수락했어요. 상담·견적 수락이나 계약 완료는 아니에요.';
  return '신청 정보가 업체에 전달되었어요. 업체 확인을 기다리고 있어요.';
}
type SessionDependencies = {
  sessionVersion: number;
  transport: PresaleFeedTransport;
  isCurrent: () => boolean;
  id: () => string;
};
/** Per-screen, memory-only history. No global query/store persistence. */
export function createPartnerRequestsSession(deps: SessionDependencies) {
  return createSession(deps);
}
/** Same consent engine, but with an owner-scoped single-request read. */
export function createPartnerRequestDetailSession(
  deps: SessionDependencies & { inquiryId: string },
) {
  return createSession(deps, uuid(deps.inquiryId) ? deps.inquiryId.toLowerCase() : null);
}
function createSession(deps: SessionDependencies, detailId?: string | null) {
  let state: PartnerRequestsSnapshot = {
    phase: 'LOADING',
    items: [],
    hasMore: false,
    message: null,
    pendingId: null,
  };
  let alive = true,
    page = 0,
    inFlight: Promise<void> | null = null;
  let frozen: {
    id: string;
    payload: {
      requestId: string;
      version: number;
      action: 'WITHDRAW';
      recipientBusinessId: number;
      confirmed: true;
    };
  } | null = null;
  const listeners = new Set<() => void>(),
    controllers = new Set<AbortController>();
  const dispose = () => {
    alive = false;
    frozen = null;
    controllers.forEach((c) => c.abort());
    controllers.clear();
    state = { phase: 'CLOSED', items: [], hasMore: false, message: null, pendingId: null };
    listeners.forEach((f) => f());
    listeners.clear();
  };
  const active = () => {
    if (alive && deps.isCurrent()) return true;
    dispose();
    return false;
  };
  const publish = (next: PartnerRequestsSnapshot) => {
    if (active()) {
      state = next;
      listeners.forEach((f) => f());
    }
  };
  const single = (work: () => Promise<void>) => {
    if (inFlight) return inFlight;
    inFlight = Promise.resolve()
      .then(work)
      .finally(() => {
        inFlight = null;
      });
    return inFlight;
  };
  async function request(path: string, init: RequestInit) {
    if (!active() || !Number.isSafeInteger(deps.sessionVersion) || deps.sessionVersion < 0)
      throw Error('Inactive');
    const c = new AbortController();
    controllers.add(c);
    const timer = setTimeout(() => c.abort(), 15000);
    try {
      const response = await deps.transport(
        path,
        { ...init, credentials: 'omit', cache: 'no-store', signal: c.signal },
        { expectedSessionVersion: deps.sessionVersion },
      );
      const envelope = object(await response.json().catch(() => null));
      if (!active() || c.signal.aborted) throw Error('Inactive');
      return { response, envelope };
    } finally {
      clearTimeout(timer);
      controllers.delete(c);
    }
  }
  async function read(nextPage: number) {
    publish({
      ...state,
      phase: nextPage === 0 ? 'LOADING' : 'WORKING',
      message: null,
      pendingId: null,
    });
    try {
      if (detailId === null) throw Error('Invalid inquiry ID');
      const { response, envelope } = await request(
        detailId === undefined
          ? `/api/v1/advertising/inquiries?partnerOnly=true&page=${nextPage}&size=20`
          : `/api/v1/advertising/inquiries/${detailId}`,
        { method: 'GET', headers: { Accept: 'application/json' } },
      );
      if (!response.ok || envelope?.success !== true || envelope.code !== 'INQUIRY_SUCCESS')
        throw Error('Invalid response');
      let rows: PartnerRequest[];
      if (detailId === undefined) {
        if (!Array.isArray(envelope.data) || envelope.data.length > 20) throw Error('Invalid list');
        rows = envelope.data.map(parse);
      } else {
        const item = parse(envelope.data);
        if (item.id.toLowerCase() !== detailId) throw Error('Wrong inquiry');
        rows = [item];
      }
      const items = nextPage === 0 ? rows : [...state.items, ...rows];
      page = nextPage;
      publish({
        phase: 'READY',
        items: [...new Map(items.map((r) => [r.id, r])).values()],
        hasMore: detailId === undefined && rows.length === 20,
        message: null,
        pendingId: null,
      });
    } catch {
      if (active())
        publish({
          ...state,
          ...(detailId !== undefined ? { items: [], hasMore: false } : {}),
          phase: 'ERROR',
          message: '요청 내역을 불러오지 못했어요. 새로고침해 주세요.',
          pendingId: null,
        });
    }
  }
  async function send(retry: boolean) {
    const pending = frozen;
    if (!pending) return;
    publish({ ...state, phase: 'WORKING', pendingId: pending.id, message: null });
    try {
      const { response, envelope } = await request(
        `/api/v1/advertising/inquiries/${pending.id}/end`,
        {
          method: 'POST',
          headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
          body: JSON.stringify(pending.payload),
        },
      );
      if (response.ok && envelope?.success === true && envelope.code === 'INQUIRY_SUCCESS') {
        const row = parse(envelope.data);
        const prior = state.items.find((r) => r.id === pending.id);
        if (
          !prior ||
          row.id !== prior.id ||
          row.businessId !== prior.businessId ||
          row.kind !== prior.kind ||
          row.resourceId !== prior.resourceId ||
          row.lifecycle !== 'WITHDRAWN'
        )
          throw Error('Wrong receipt');
        frozen = null;
        publish({
          ...state,
          phase: 'READY',
          pendingId: null,
          message: null,
          items: state.items.map((r) => (r.id === row.id ? row : r)),
        });
        return;
      }
      if (
        !retry &&
        response.status >= 400 &&
        response.status < 500 &&
        envelope?.success === false
      ) {
        frozen = null;
        publish({
          ...state,
          phase: 'ERROR',
          pendingId: null,
          message: '요청 상태가 변경되었어요. 새로고침한 뒤 다시 확인해 주세요.',
        });
        return;
      }
    } catch {
      /* No response/error payloads are shown or logged. */
    }
    if (active())
      publish({
        ...state,
        phase: 'UNCERTAIN',
        pendingId: pending.id,
        message: '철회 결과를 확인하지 못했어요. 같은 요청으로 다시 확인해 주세요.',
      });
  }
  return {
    getSnapshot: () => state,
    subscribe: (fn: () => void) => {
      listeners.add(fn);
      return () => {
        listeners.delete(fn);
      };
    },
    load: () =>
      !active() || ['WORKING', 'UNCERTAIN'].includes(state.phase)
        ? Promise.resolve()
        : single(() => read(0)),
    more: () =>
      !active() || detailId !== undefined || state.phase !== 'READY' || !state.hasMore
        ? Promise.resolve()
        : single(() => read(page + 1)),
    withdraw: (id: string, confirmed: boolean) => {
      if (!active() || state.phase !== 'READY' || !confirmed) return Promise.resolve();
      const row = state.items.find((r) => r.id === id);
      if (!row || row.lifecycle !== 'ACTIVE') return Promise.resolve();
      const requestId = deps.id();
      if (!uuid(requestId)) return Promise.resolve();
      frozen = {
        id,
        payload: {
          requestId,
          version: row.version,
          action: 'WITHDRAW',
          recipientBusinessId: row.businessId,
          confirmed: true,
        },
      };
      publish({ ...state, phase: 'WORKING', pendingId: id, message: null });
      return single(() => send(false));
    },
    retry: () =>
      !active() || state.phase !== 'UNCERTAIN' || !frozen
        ? Promise.resolve()
        : single(() => send(true)),
    dispose,
  };
}
export type PartnerRequestsSession = ReturnType<typeof createPartnerRequestsSession>;
