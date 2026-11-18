import type { BusinessType } from './businesses';
import { request } from './client';

/**
 * 관리자 이사·인테리어 제휴 프로필 API(BE-046, FE-036). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * 사업자 하나에 프로필 하나. details 는 전체 교체이고, 초안도 소개·상담처 등 기본 값은 서버가 검사합니다.
 */
export type PartnerServiceType = Extract<BusinessType, 'MOVING_PARTNER' | 'INTERIOR_PARTNER'>;
export type PartnerStatus =
  'DRAFT' | 'PENDING_REVIEW' | 'ACTIVE' | 'NEEDS_CORRECTION' | 'REJECTED' | 'SUSPENDED' | 'EXPIRED';
export type PriceMode = 'UNKNOWN' | 'FROM' | 'RANGE';
export type PartnerDecision = 'APPROVE' | 'NEEDS_CORRECTION' | 'REJECT';

export interface WorkCase {
  title: string;
  description: string;
  materialReference: string;
  rightsEvidence: string;
}

export interface PartnerContent {
  displayName: string;
  introduction: string;
  publicContact: string;
  workCases: WorkCase[];
  priceGuidance: {
    mode: PriceMode;
    minWon: number | null;
    maxWon: number | null;
    basis: string | null;
    asOf: string | null;
    source: string | null;
  };
  contract: {
    reference: string | null;
    version: string | null;
    startsAt: string | null;
    endsAt: string | null;
  } | null;
}

export interface PartnerDetails {
  serviceType: PartnerServiceType;
  serviceRegionCodes: string[];
  content: PartnerContent;
}

export interface PartnerReviewChecks {
  contract: boolean;
  rights: boolean;
  contact: boolean;
  priceGuidance: boolean;
}

export interface PartnerReview {
  decision: PartnerDecision;
  checks: PartnerReviewChecks;
  evidenceReferences: string[];
  reason: string;
}

export interface Partner {
  partnerId: number;
  businessId: number;
  details: PartnerDetails;
  status: PartnerStatus;
  version: number;
  approvedBusinessVersion: number | null;
  approvedAt: string | null;
  createdByAdminId: number | null;
  updatedByAdminId: number | null;
  createdAt: string;
  updatedAt: string;
  readiness: { candidateEligible: boolean; blockers: string[] };
  externalDisplayEnabled: boolean;
  inquiryEnabled: boolean;
}

export interface PartnerAudit {
  auditId: number;
  actorAdminId: number | null;
  action: 'CREATE' | 'UPDATE' | 'STATUS' | 'REVIEW' | 'DELETE' | string;
  fromStatus: PartnerStatus | null;
  toStatus: PartnerStatus | null;
  partnerVersion: number;
  review: (PartnerReview & { version: number; businessVersion: number }) | null;
  reason: string | null;
  createdAt: string;
}

export interface PageOf<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  hasNext: boolean;
}

export interface PartnerListFilter {
  type?: PartnerServiceType;
  regionCode?: string;
}

const BASE = '/bm/partners';

export const partnerKeys = {
  all: ['partners'] as const,
  lists: () => [...partnerKeys.all, 'list'] as const,
  list: (filter: PartnerListFilter, page: number, size: number) =>
    [...partnerKeys.lists(), filter, page, size] as const,
  detail: (id: number) => [...partnerKeys.all, 'detail', id] as const,
  audits: (id: number) => [...partnerKeys.all, 'audits', id] as const,
};

export function getPartners(
  filter: PartnerListFilter,
  page: number,
  size: number,
): Promise<PageOf<Partner>> {
  return request(BASE, { query: { ...filter, page, size } });
}

export function getPartner(id: number): Promise<Partner> {
  return request(`${BASE}/${id}`);
}

export function getPartnerAudits(id: number): Promise<PageOf<PartnerAudit>> {
  return request(`${BASE}/${id}/audits`, { query: { page: 0, size: 50 } });
}

export function createPartner(
  clientRequestId: string,
  businessId: number,
  details: PartnerDetails,
): Promise<Partner> {
  return request(BASE, { method: 'POST', body: { clientRequestId, businessId, details } });
}

/** 내용을 고치면 승인이 풀리고 작성 중(DRAFT)으로 돌아갑니다. */
export function updatePartner(
  id: number,
  version: number,
  details: PartnerDetails,
  reason: string,
): Promise<Partner> {
  return request(`${BASE}/${id}`, { method: 'PUT', body: { version, details, reason } });
}

export function changePartnerStatus(
  id: number,
  version: number,
  status: PartnerStatus,
  reason: string,
): Promise<Partner> {
  return request(`${BASE}/${id}/status`, { method: 'PATCH', body: { version, status, reason } });
}

/** businessVersion 은 지금 업체 version. 그사이 업체가 바뀌었으면 서버가 409 로 거절합니다. */
export function reviewPartner(
  id: number,
  version: number,
  businessVersion: number,
  review: PartnerReview,
): Promise<Partner> {
  return request(`${BASE}/${id}/reviews`, {
    method: 'POST',
    body: { version, businessVersion, ...review },
  });
}

export function deletePartner(id: number, version: number, reason: string): Promise<null> {
  return request(`${BASE}/${id}`, { method: 'DELETE', body: { version, reason } });
}
