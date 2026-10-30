import { ApiError, request } from './client';
export interface InquiryRow {
  id: string;
  businessId: number;
  kind: string;
  resourceId: number;
  lifecycle: string;
  contactStatus: string;
  deliveryStatus: string;
  receivedAt: string;
  deliveredAt: string | null;
  version: number;
  deletionFollowUp: string;
  billingCandidate: boolean;
}
export interface InquiryContact {
  displayName: string;
  phone: string;
  desiredDistrict: string | null;
  desiredDate: string | null;
}
export type InquiryAction =
  | 'CONTACT_REACHABLE'
  | 'CONTACT_UNREACHABLE'
  | 'DELIVER'
  | 'PURPOSE_COMPLETED'
  | 'DELETION_REQUESTED'
  | 'DELETION_CONFIRMED';
export type ActionBody = {
  requestId: string;
  version: number;
  action: InquiryAction;
  recipientBusinessId: number;
  confirmed: true;
};
export interface AdPerformanceRow {
  date: string;
  businessId: number;
  kind: string;
  resourceId: number;
  placement: string;
  observedImpressions: number;
  qualifiedImpressions: number;
  observedClicks: number;
  qualifiedClicksInPeriod: number;
  attributedClicks: number;
  qualifiedDetailViews: number;
  excludedEvents: number;
  ctrPercent: number | null;
}
export interface InquiryPerformanceRow {
  date: string;
  businessId: number;
  kind: string;
  stage: string;
  count: number;
}
export interface PerformanceReport {
  asOf: string;
  measurement: string;
  retentionLimited: boolean;
  ads: AdPerformanceRow[];
  inquiries: InquiryPerformanceRow[];
  unavailableStages: Record<string, string>;
}
const broken = () => new ApiError(502, null, '서버 응답을 확인할 수 없어요. 다시 조회해 주세요.');
const integer = (v: unknown) => typeof v === 'number' && Number.isSafeInteger(v) && v >= 0;
function inquiry(value: unknown): InquiryRow {
  const r = value as InquiryRow | null;
  if (
    !r ||
    typeof r.id !== 'string' ||
    !/^[a-f0-9-]{36}$/i.test(r.id) ||
    !integer(r.businessId) ||
    r.businessId < 1 ||
    !integer(r.resourceId) ||
    !integer(r.version) ||
    typeof r.receivedAt !== 'string' ||
    !Number.isFinite(Date.parse(r.receivedAt)) ||
    !['kind', 'lifecycle', 'contactStatus', 'deliveryStatus', 'deletionFollowUp'].every(
      (k) => typeof (r as unknown as Record<string, unknown>)[k] === 'string',
    )
  )
    throw broken();
  // Only list/status fields enter the query cache, even if an unexpected server property appears.
  return {
    id: r.id,
    businessId: r.businessId,
    kind: r.kind,
    resourceId: r.resourceId,
    lifecycle: r.lifecycle,
    contactStatus: r.contactStatus,
    deliveryStatus: r.deliveryStatus,
    receivedAt: r.receivedAt,
    deliveredAt: r.deliveredAt,
    version: r.version,
    deletionFollowUp: r.deletionFollowUp,
    billingCandidate: r.billingCandidate,
  };
}
export async function getInquiries(page: number, signal?: AbortSignal) {
  const data = await request<unknown>('/bm/inquiries', { query: { page, size: 20 }, signal });
  if (!Array.isArray(data)) throw broken();
  return data.map(inquiry);
}
export async function getInquiry(id: string, signal?: AbortSignal) {
  return inquiry(await request('/bm/inquiries/' + encodeURIComponent(id), { signal }));
}
export async function readInquiryContact(
  id: string,
  signal?: AbortSignal,
): Promise<InquiryContact> {
  const data = await request<InquiryContact>(
    '/bm/inquiries/' + encodeURIComponent(id) + '/contact',
    { signal },
  );
  if (!data || typeof data.displayName !== 'string' || typeof data.phone !== 'string')
    throw broken();
  return {
    displayName: data.displayName,
    phone: data.phone,
    desiredDistrict: data.desiredDistrict,
    desiredDate: data.desiredDate,
  };
}
export async function actInquiry(id: string, body: ActionBody) {
  return inquiry(
    await request('/bm/inquiries/' + encodeURIComponent(id) + '/actions', { method: 'POST', body }),
  );
}
export async function getPerformance(
  from: string,
  to: string,
  businessId?: number,
  signal?: AbortSignal,
): Promise<PerformanceReport> {
  const data = await request<PerformanceReport>('/bm/performance', {
    query: { from, to, businessId },
    signal,
  });
  if (
    !data ||
    !Array.isArray(data.ads) ||
    !Array.isArray(data.inquiries) ||
    typeof data.asOf !== 'string' ||
    !data.unavailableStages ||
    typeof data.unavailableStages !== 'object'
  )
    throw broken();
  for (const row of data.ads)
    if (
      ![
        'observedImpressions',
        'qualifiedImpressions',
        'observedClicks',
        'qualifiedClicksInPeriod',
        'attributedClicks',
        'qualifiedDetailViews',
        'excludedEvents',
      ].every((k) => integer((row as unknown as Record<string, unknown>)[k]))
    )
      throw broken();
  for (const row of data.inquiries) if (!integer(row.count)) throw broken();
  return data;
}
