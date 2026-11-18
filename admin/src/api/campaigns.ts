import { request } from './client';

/**
 * 관리자 분양·미분양 광고 캠페인 API(BE-044, FE-036). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * details 는 전체 스냅샷이라 수정도 전체 교체이고, 초안(DRAFT)은 빈 값을 허용합니다.
 * 시각(startsAt 등)은 ISO Instant, 기준일(asOf)은 YYYY-MM-DD, 금액은 원 단위 정수입니다.
 */
export type CampaignType = 'PRESALE' | 'UNSOLD';
export type CampaignPlacement = 'MAP' | 'LIST' | 'DETAIL';
export type CampaignStatus = 'DRAFT' | 'PENDING_REVIEW' | 'APPROVED' | 'SUSPENDED' | 'EXPIRED';

export interface CampaignDetails {
  type: CampaignType | null;
  siteName: string | null;
  address: string | null;
  latitude: number | null;
  longitude: number | null;
  regionCode: string | null;
  placements: CampaignPlacement[];
  title: string | null;
  description: string | null;
  landingUrl: string | null;
  publicContact: string | null;
  supply: {
    totalUnits: number | null;
    availableUnits: number | null;
    asOf: string | null;
    source: string | null;
  } | null;
  price: {
    minWon: number | null;
    maxWon: number | null;
    basis: string | null;
    asOf: string | null;
    source: string | null;
  } | null;
  material: { reference: string | null; rightsEvidence: string | null } | null;
  contract: {
    reference: string | null;
    version: string | null;
    startsAt: string | null;
    endsAt: string | null;
  } | null;
  startsAt: string | null;
  endsAt: string | null;
  budgetWon: number | null;
}

export interface CampaignEligibility {
  contentEligible: boolean;
  displayEligible: boolean;
  phase: string;
  blockers: string[];
}

export interface Campaign {
  campaignId: number;
  businessId: number;
  details: CampaignDetails;
  revision: number;
  approvedRevision: number | null;
  version: number;
  status: CampaignStatus;
  eligibility: CampaignEligibility;
  externalDisplayEnabled: boolean;
  createdByAdminId: number | null;
  updatedByAdminId: number | null;
  legacyActorHistory: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface CampaignList {
  items: Campaign[];
  page: number;
  size: number;
  totalElements: number;
  hasNext: boolean;
}

export interface CampaignReview {
  decision: 'APPROVE' | 'REQUEST_CHANGES';
  checks: { contract: boolean; rights: boolean; source: boolean; claims: boolean };
  evidenceReferences: string[];
  reason: string;
}

export interface CampaignAudit {
  auditId: number;
  actorAdminId: number | null;
  action: string;
  fromStatus: CampaignStatus | null;
  toStatus: CampaignStatus;
  revision: number;
  campaignVersion: number;
  decision: 'APPROVE' | 'REQUEST_CHANGES' | null;
  reason: string;
  createdAt: string;
}

export interface CampaignAuditList extends Omit<CampaignList, 'items'> {
  items: CampaignAudit[];
}

const BASE = '/bm/presale-campaigns';

export const campaignKeys = {
  all: ['campaigns'] as const,
  lists: () => [...campaignKeys.all, 'list'] as const,
  list: (page: number, size: number) => [...campaignKeys.lists(), page, size] as const,
  detail: (id: number) => [...campaignKeys.all, 'detail', id] as const,
  audits: (id: number) => [...campaignKeys.all, 'audits', id] as const,
};

export function getCampaigns(page: number, size: number): Promise<CampaignList> {
  return request(BASE, { query: { page, size } });
}

export function getCampaign(id: number): Promise<Campaign> {
  return request(`${BASE}/${id}`);
}

export function getCampaignAudits(id: number): Promise<CampaignAuditList> {
  return request(`${BASE}/${id}/audits`, { query: { page: 0, size: 50 } });
}

export function createCampaign(
  clientRequestId: string,
  businessId: number,
  details: CampaignDetails,
): Promise<Campaign> {
  return request(BASE, { method: 'POST', body: { clientRequestId, businessId, details } });
}

/** 소재를 고치면 새 revision 이 생기고 승인이 풀려 작성 중(DRAFT)으로 돌아갑니다. */
export function updateCampaign(
  id: number,
  version: number,
  details: CampaignDetails,
  reason: string,
): Promise<Campaign> {
  return request(`${BASE}/${id}`, { method: 'PUT', body: { version, details, reason } });
}

export function changeCampaignStatus(
  id: number,
  version: number,
  status: CampaignStatus,
  reason: string,
): Promise<Campaign> {
  return request(`${BASE}/${id}/status`, { method: 'PATCH', body: { version, status, reason } });
}

export function reviewCampaign(
  id: number,
  version: number,
  revision: number,
  review: CampaignReview,
): Promise<Campaign> {
  return request(`${BASE}/${id}/reviews`, {
    method: 'POST',
    body: { version, revision, ...review },
  });
}

export function deleteCampaign(id: number, version: number, reason: string): Promise<null> {
  return request(`${BASE}/${id}`, { method: 'DELETE', body: { version, reason } });
}
