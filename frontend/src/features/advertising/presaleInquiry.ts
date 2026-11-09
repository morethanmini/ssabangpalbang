import type { PresaleFeedTransport } from './presaleFeed';
import {
  isSeoulDistrict,
  validatePartnerFields,
  type PartnerFields,
  type PartnerFieldErrors,
  type PartnerInquiryKind,
} from './partnerInquiry';

export type AppInquiryKind = 'PRESALE' | 'BROKER_LISTING' | PartnerInquiryKind;
export type InquiryTerms = {
  kind: AppInquiryKind;
  resourceId: number;
  version: string;
  notice: string;
  recipientBusinessId: number;
  recipientName: string;
  purpose: string;
  fields: string[];
  unprocessedMaxDays: number;
  evidenceRetentionDays: number;
  allowedDistrictCodes?: string[];
};
export type InquiryReceipt = {
  id: string;
  lifecycle: string;
  deliveryStatus: 'NOT_DELIVERED' | 'DELIVERED';
  receivedAt: string;
};
export type InquiryPhase =
  | 'LOADING'
  | 'EDITING'
  | 'SUBMITTING'
  | 'UNCERTAIN'
  | 'RECEIVED'
  | 'UNAVAILABLE'
  | 'ERROR'
  | 'CLOSED';
export type InquirySnapshot = PartnerFields & {
  phase: InquiryPhase;
  terms: InquiryTerms | null;
  displayName: string;
  phone: string;
  agreed: boolean;
  contactConfirmed: boolean;
  message: string | null;
  result: InquiryReceipt | null;
  fieldErrors: PartnerFieldErrors;
};
type Fields = Pick<InquirySnapshot, 'displayName' | 'phone' | 'agreed' | 'contactConfirmed'> &
  PartnerFields;
type Payload = {
  requestId: string;
  kind: AppInquiryKind;
  resourceId: number;
  recipientBusinessId: number;
  consentVersion: string;
  agreed: true;
  contactConfirmed: true;
  displayName: string;
  phone: string;
  desiredDistrict?: string;
  desiredDate?: string | null;
  housingAreaSqm?: number | null;
  requestNote?: string | null;
};
const empty = (phase: InquiryPhase): InquirySnapshot => ({
  phase,
  terms: null,
  displayName: '',
  phone: '',
  agreed: false,
  contactConfirmed: false,
  message: null,
  result: null,
  desiredDistrict: '',
  desiredDate: '',
  housingAreaSqm: '',
  requestNote: '',
  fieldErrors: {},
});
const object = (v: unknown): Record<string, unknown> | null =>
  v !== null && typeof v === 'object' && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
const text = (v: unknown, max: number): v is string =>
  typeof v === 'string' && !!v.trim() && v.length <= max;
const positive = (v: unknown): v is number => Number.isSafeInteger(v) && (v as number) > 0;
const uuid = (v: unknown): v is string =>
  typeof v === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
class TermsFailure extends Error {
  constructor(readonly unavailable: boolean) {
    super('문의 안내 확인 실패');
  }
}
function parseTerms(v: unknown, resourceId: number, kind: AppInquiryKind): InquiryTerms {
  const t = object(v);
  if (
    !t ||
    t.kind !== kind ||
    t.resourceId !== resourceId ||
    !text(t.version, 100) ||
    !text(t.notice, 10000) ||
    !positive(t.recipientBusinessId) ||
    !text(t.recipientName, 200) ||
    !text(t.purpose, 500) ||
    !Array.isArray(t.fields) ||
    t.fields.length < 1 ||
    t.fields.length > 20 ||
    !t.fields.every((x) => text(x, 300)) ||
    !positive(t.unprocessedMaxDays) ||
    t.unprocessedMaxDays > 3650 ||
    !positive(t.evidenceRetentionDays) ||
    t.evidenceRetentionDays > 3650
  )
    throw new TermsFailure(false);
  const partner = kind === 'MOVING' || kind === 'INTERIOR';
  if (
    partner &&
    (!Array.isArray(t.allowedDistrictCodes) ||
      t.allowedDistrictCodes.length < 1 ||
      t.allowedDistrictCodes.length > 25 ||
      !t.allowedDistrictCodes.every(isSeoulDistrict))
  )
    throw new TermsFailure(false);
  return {
    kind,
    resourceId,
    version: t.version,
    notice: t.notice,
    recipientBusinessId: t.recipientBusinessId,
    recipientName: t.recipientName,
    purpose: t.purpose,
    fields: [...t.fields] as string[],
    unprocessedMaxDays: t.unprocessedMaxDays,
    evidenceRetentionDays: t.evidenceRetentionDays,
    ...(partner ? { allowedDistrictCodes: [...(t.allowedDistrictCodes as string[])] } : {}),
  };
}
function parseReceipt(v: unknown, p: Payload): InquiryReceipt | null {
  const r = object(v);
  if (
    !r ||
    !uuid(r.id) ||
    r.businessId !== p.recipientBusinessId ||
    r.resourceId !== p.resourceId ||
    r.kind !== p.kind ||
    !['ACTIVE', 'CANCELLED', 'WITHDRAWN', 'COMPLETED', 'EXPIRED'].includes(r.lifecycle as string) ||
    !['NOT_DELIVERED', 'DELIVERED'].includes(r.deliveryStatus as string) ||
    typeof r.receivedAt !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T/.test(r.receivedAt) ||
    !Number.isFinite(Date.parse(r.receivedAt))
  )
    return null;
  return {
    id: r.id,
    lifecycle: r.lifecycle as string,
    deliveryStatus: r.deliveryStatus as InquiryReceipt['deliveryStatus'],
    receivedAt: r.receivedAt,
  };
}
/** Screen-local only. Never install in a global store or Query cache; dispose on every activity exit. */
type SessionDependencies = {
  sessionVersion: number;
  transport: PresaleFeedTransport;
  id: () => string;
  isCurrent: () => boolean;
  now?: () => number;
};
export function createPresaleInquirySession(deps: SessionDependencies & { campaignId: number }) {
  return createInquirySession({ ...deps, kind: 'PRESALE', resourceId: deps.campaignId });
}
export function createListingInquirySession(deps: SessionDependencies & { listingId: number }) {
  return createInquirySession({ ...deps, kind: 'BROKER_LISTING', resourceId: deps.listingId });
}
export function createPartnerInquirySession(
  deps: SessionDependencies & {
    profileId: number;
    kind: PartnerInquiryKind;
    initialDistrict?: string;
  },
) {
  return createInquirySession({ ...deps, resourceId: deps.profileId });
}
function createInquirySession(
  deps: SessionDependencies & {
    kind: AppInquiryKind;
    resourceId: number;
    initialDistrict?: string;
  },
) {
  const partner = deps.kind === 'MOVING' || deps.kind === 'INTERIOR';
  let state = empty('LOADING'),
    alive = true,
    inFlight: Promise<void> | null = null,
    frozen: Payload | null = null;
  const listeners = new Set<() => void>(),
    controllers = new Set<AbortController>();
  const current = () => alive && deps.isCurrent();
  const publish = (next: InquirySnapshot) => {
    if (!current()) return;
    state = next;
    listeners.forEach((fn) => fn());
  };
  const dispose = () => {
    alive = false;
    frozen = null;
    controllers.forEach((c) => c.abort());
    controllers.clear();
    state = empty('CLOSED');
    listeners.forEach((fn) => fn());
    listeners.clear();
  };
  const active = () => {
    if (current()) return true;
    dispose();
    return false;
  };
  async function request(path: string, init: RequestInit) {
    if (!active()) throw new Error('화면 비활성');
    const c = new AbortController();
    controllers.add(c);
    const timer = setTimeout(() => c.abort(), 15000);
    try {
      const response = await deps.transport(
        path,
        { ...init, credentials: 'omit', cache: 'no-store', signal: c.signal },
        { expectedSessionVersion: deps.sessionVersion },
      );
      const body: unknown = await response.json().catch(() => null);
      if (!active() || c.signal.aborted) throw new Error('화면 비활성');
      return { response, envelope: object(body) };
    } finally {
      clearTimeout(timer);
      controllers.delete(c);
    }
  }
  async function readTerms() {
    if (
      !positive(deps.resourceId) ||
      !Number.isSafeInteger(deps.sessionVersion) ||
      deps.sessionVersion < 0
    )
      throw new TermsFailure(true);
    const { response, envelope } = await request(
      `/api/v1/advertising/inquiries/${partner ? 'partner' : deps.kind === 'PRESALE' ? 'presale' : 'listing'}/${deps.resourceId}/terms`,
      { method: 'GET', headers: { Accept: 'application/json' } },
    );
    if (!response.ok || envelope?.success !== true || envelope.code !== 'INQUIRY_SUCCESS')
      throw new TermsFailure([401, 403, 404, 409, 503].includes(response.status));
    return parseTerms(envelope.data, deps.resourceId, deps.kind);
  }
  function single(work: () => Promise<void>) {
    if (inFlight) return inFlight;
    inFlight = Promise.resolve()
      .then(work)
      .finally(() => {
        inFlight = null;
      });
    return inFlight;
  }
  function failedTerms(e: unknown) {
    if (!active()) return;
    frozen = null;
    publish({
      ...empty(e instanceof TermsFailure && e.unavailable ? 'UNAVAILABLE' : 'ERROR'),
      message:
        e instanceof TermsFailure && e.unavailable
          ? '현재 상담 신청을 받을 수 없어요. 잠시 후 다시 확인해 주세요.'
          : '상담 안내를 불러오지 못했어요. 다시 시도해 주세요.',
    });
  }
  async function send(p: Payload, rechecking: boolean) {
    try {
      const { response, envelope } = await request('/api/v1/advertising/inquiries', {
        method: 'POST',
        headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
        body: JSON.stringify(p),
      });
      const result =
        response.ok && envelope?.success === true && envelope.code === 'INQUIRY_SUCCESS'
          ? parseReceipt(envelope.data, p)
          : null;
      if (result) {
        frozen = null;
        publish({ ...empty('RECEIVED'), result });
        return;
      }
      // A definite initial rejection is not a submitted lead. Never unlock an ambiguous replay.
      if (
        !rechecking &&
        response.status >= 400 &&
        response.status < 500 &&
        envelope?.success === false
      ) {
        frozen = null;
        publish({
          ...empty('UNAVAILABLE'),
          message: '신청 조건이 변경되었거나 접수할 수 없는 광고예요. 안내를 다시 확인해 주세요.',
        });
        return;
      }
    } catch {
      /* Never expose response/error bodies containing contact information. */
    }
    if (active())
      publish({
        ...state,
        phase: 'UNCERTAIN',
        message: '접수 결과를 확인하지 못했어요. 같은 신청으로 다시 확인해 주세요.',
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
    load: () => {
      if (!active() || ['UNCERTAIN', 'RECEIVED', 'SUBMITTING'].includes(state.phase))
        return Promise.resolve();
      return single(async () => {
        publish(empty('LOADING'));
        try {
          const terms = await readTerms();
          publish({
            ...empty('EDITING'),
            terms,
            desiredDistrict: terms.allowedDistrictCodes?.includes(deps.initialDistrict ?? '')
              ? deps.initialDistrict!
              : '',
          });
        } catch (e) {
          failedTerms(e);
        }
      });
    },
    update: (patch: Partial<Fields>) => {
      if (!active() || state.phase !== 'EDITING') return;
      publish({ ...state, ...patch, message: null, fieldErrors: {} });
    },
    submit: () => {
      if (!active()) return Promise.resolve();
      if (state.phase === 'SUBMITTING') return inFlight ?? Promise.resolve();
      if (state.phase !== 'EDITING' || !state.terms) return Promise.resolve();
      const displayName = state.displayName.trim(),
        phone = state.phone.replace(/[\s()-]/g, '');
      if (!state.agreed || !state.contactConfirmed) {
        publish({ ...state, message: '연락처 확인과 정보 제공 동의를 모두 확인해 주세요.' });
        return Promise.resolve();
      }
      if (
        !displayName ||
        displayName.length > 40 ||
        /\p{Cc}/u.test(displayName) ||
        !/^01[016789][0-9]{7,8}$/.test(phone)
      ) {
        publish({ ...state, message: '표시 이름과 휴대전화 번호를 확인해 주세요.' });
        return Promise.resolve();
      }
      const fieldErrors = partner
        ? validatePartnerFields(
            state,
            state.terms.allowedDistrictCodes ?? [],
            deps.now?.() ?? Date.now(),
          )
        : {};
      if (Object.keys(fieldErrors).length) {
        publish({ ...state, fieldErrors, message: '입력한 상담 정보를 확인해 주세요.' });
        return Promise.resolve();
      }
      const accepted = state.terms;
      publish({ ...state, phase: 'SUBMITTING', message: null });
      return single(async () => {
        let latest: InquiryTerms;
        try {
          latest = await readTerms();
        } catch (e) {
          failedTerms(e);
          return;
        }
        if (!active()) return;
        if (JSON.stringify(latest) !== JSON.stringify(accepted)) {
          const ownerChanged = latest.recipientBusinessId !== accepted.recipientBusinessId;
          publish({
            ...state,
            phase: 'EDITING',
            terms: latest,
            agreed: false,
            contactConfirmed: false,
            displayName: ownerChanged ? '' : state.displayName,
            phone: ownerChanged ? '' : state.phone,
            desiredDistrict:
              ownerChanged || !latest.allowedDistrictCodes?.includes(state.desiredDistrict)
                ? ''
                : state.desiredDistrict,
            desiredDate: ownerChanged ? '' : state.desiredDate,
            housingAreaSqm: ownerChanged ? '' : state.housingAreaSqm,
            requestNote: ownerChanged ? '' : state.requestNote,
            message: '상담 안내가 변경되었어요. 내용을 확인한 뒤 다시 동의해 주세요.',
          });
          return;
        }
        const requestId = deps.id();
        if (!uuid(requestId)) {
          publish({
            ...state,
            phase: 'EDITING',
            message: '신청을 준비하지 못했어요. 다시 시도해 주세요.',
          });
          return;
        }
        frozen = {
          requestId,
          kind: deps.kind,
          resourceId: deps.resourceId,
          recipientBusinessId: latest.recipientBusinessId,
          consentVersion: latest.version,
          agreed: true,
          contactConfirmed: true,
          displayName,
          phone,
          ...(partner
            ? {
                desiredDistrict: state.desiredDistrict,
                desiredDate: state.desiredDate.trim() || null,
                housingAreaSqm: state.housingAreaSqm.trim() ? Number(state.housingAreaSqm) : null,
                requestNote: state.requestNote.trim().replace(/\r\n?/g, '\n') || null,
              }
            : {}),
        };
        await send(frozen, false);
      });
    },
    retry: () => {
      if (!active()) return Promise.resolve();
      if (state.phase === 'SUBMITTING') return inFlight ?? Promise.resolve();
      if (state.phase !== 'UNCERTAIN' || !frozen) return Promise.resolve();
      const payload = frozen;
      publish({ ...state, phase: 'SUBMITTING', message: null });
      return single(() => send(payload, true));
    },
    dispose,
  };
}
export type PresaleInquirySession = ReturnType<typeof createPresaleInquirySession>;
