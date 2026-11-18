import type {
  ActionBody,
  InquiryAction,
  InquiryContact,
  InquiryRow,
  PerformanceReport,
} from '@/api/bmOperations';
export const ACTION_LABELS: Record<InquiryAction, string> = {
  CONTACT_REACHABLE: '연락 가능 확인',
  CONTACT_UNREACHABLE: '연락 불가 기록',
  DELIVER: '수동 전달 사실 기록',
  PURPOSE_COMPLETED: '상담 목적 달성',
  DELETION_REQUESTED: '업체 삭제 요청 기록',
  DELETION_CONFIRMED: '업체 삭제 확인',
};
export const KIND_LABELS: Record<string, string> = {
  PRESALE: '분양',
  MOVING: '이사',
  INTERIOR: '인테리어',
  BROKER_LISTING: '중개 매물',
};
export const LIFECYCLE_LABELS: Record<string, string> = {
  ACTIVE: '진행',
  CANCELLED: '취소',
  WITHDRAWN: '철회',
  EXPIRED: '만료',
  COMPLETED: '목적 달성',
};
export async function publishIfCurrent<T>(
  load: () => Promise<T>,
  isCurrent: () => boolean,
  publish: (value: T) => void,
): Promise<void> {
  const value = await load();
  if (isCurrent()) publish(value);
}
export function availableActions(row: InquiryRow): InquiryAction[] {
  const result: InquiryAction[] = [];
  if (row.lifecycle === 'ACTIVE') {
    if (row.deliveryStatus === 'NOT_DELIVERED') {
      result.push('CONTACT_REACHABLE', 'CONTACT_UNREACHABLE');
      if (row.contactStatus === 'REACHABLE') result.push('DELIVER');
    }
    result.push('PURPOSE_COMPLETED');
  }
  if (row.deletionFollowUp === 'REQUIRED') result.push('DELETION_REQUESTED');
  if (row.deletionFollowUp === 'REQUESTED') result.push('DELETION_CONFIRMED');
  return result;
}
export function createActionRunner(
  send: (id: string, body: ActionBody) => Promise<InquiryRow>,
  id: () => string,
) {
  let flight: Promise<InquiryRow> | null = null,
    pendingKey = '',
    lastKey = '',
    requestId = '';
  return {
    run: (row: InquiryRow, action: InquiryAction) => {
      if (!availableActions(row).includes(action))
        return Promise.reject(new Error('현재 상태에서는 처리할 수 없어요.'));
      const key = `${row.id}:${row.businessId}:${row.version}:${action}`;
      if (flight)
        return key === pendingKey
          ? flight
          : Promise.reject(new Error('이전 처리를 기다려 주세요.'));
      if (key !== lastKey) {
        lastKey = key;
        requestId = id();
      }
      pendingKey = key;
      flight = send(row.id, {
        requestId,
        version: row.version,
        action,
        recipientBusinessId: row.businessId,
        confirmed: true,
      }).finally(() => {
        flight = null;
      });
      return flight;
    },
  };
}
export function createContactSession(deps: {
  read: (id: string, signal: AbortSignal) => Promise<InquiryContact>;
  publish: (value: InquiryContact | null) => void;
  isCurrent: () => boolean;
}) {
  let alive = true,
    epoch = 0,
    controller: AbortController | null = null;
  const clear = () => {
    epoch++;
    controller?.abort();
    controller = null;
    if (alive) deps.publish(null);
  };
  return {
    clear,
    activate: () => {
      epoch++;
      controller?.abort();
      controller = null;
      alive = true;
      deps.publish(null);
    },
    dispose: () => {
      clear();
      alive = false;
    },
    show: async (id: string) => {
      clear();
      if (!alive || !deps.isCurrent()) return;
      const revision = epoch,
        active = new AbortController();
      controller = active;
      const contact = await deps.read(id, active.signal);
      if (alive && revision === epoch && deps.isCurrent() && !active.signal.aborted)
        deps.publish(contact);
    },
  };
}
export function validatePeriod(from: string, to: string) {
  const valid = (s: string) =>
    /^\d{4}-\d{2}-\d{2}$/.test(s) &&
    Number.isFinite(Date.parse(s)) &&
    new Date(s).toISOString().slice(0, 10) === s;
  if (!valid(from) || !valid(to)) return false;
  const days = (Date.parse(to) - Date.parse(from)) / 86400000;
  return days > 0 && days <= 93;
}
export function performanceTotals(report: PerformanceReport) {
  const impressions = report.ads.reduce((n, r) => n + r.qualifiedImpressions, 0),
    clicks = report.ads.reduce((n, r) => n + r.attributedClicks, 0),
    details = report.ads.reduce((n, r) => n + r.qualifiedDetailViews, 0);
  return {
    impressions,
    clicks,
    details,
    ctr: impressions === 0 ? null : Math.round((clicks / impressions) * 10000) / 100,
  };
}
type PerformancePeriod = { from: string; to: string; businessId: number | undefined };
export async function applyPerformancePeriod<T>(
  current: PerformancePeriod,
  next: PerformancePeriod,
  apply: (value: PerformancePeriod) => void,
  refresh: () => Promise<T>,
): Promise<T | undefined> {
  if (
    current.from === next.from &&
    current.to === next.to &&
    current.businessId === next.businessId
  )
    return refresh();
  apply(next);
}
export function unavailableStageLabel(stage: string) {
  return (
    (
      {
        recipientAcceptance: '업체 수락',
        validInquiry: '유효 상담',
        contractInvoicePayment: '계약·청구·입금',
      } as Record<string, string>
    )[stage] ?? stage
  );
}
export function inquiryStageLabel(stage: string) {
  return (
    ({
      INQUIRY_RECEIVED: '접수',
      INQUIRY_DELIVERED: '수동 전달 기록',
      INQUIRY_COMPLETED: '상담 목적 달성',
      INQUIRY_ACCEPTED: '업체 수락',
      INQUIRY_REJECTED: '업체 거절',
      INQUIRY_VALID: '현재 유효 상담',
      INQUIRY_INVALID: '무효 상담',
      INQUIRY_DISPUTED: '이의제기 보류',
    } as Record<string, string>)[stage] ?? stage
  );
}
