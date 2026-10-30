import { request } from './client';
import type { PageOf } from './partners';

/**
 * 관리자 중개사무소 API(BE-049, FE-036). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * 공인중개사 업체 하나에 사무소 하나. 매물은 확인(VERIFIED)된 사무소에만 연결해 검수할 수 있습니다.
 */
export type BrokerStatus =
  | 'DRAFT'
  | 'PENDING_REVIEW'
  | 'VERIFIED'
  | 'NEEDS_CORRECTION'
  | 'REJECTED'
  | 'SUSPENDED'
  | 'EXPIRED';
export type BrokerDecision = 'CONFIRM' | 'NEEDS_CORRECTION' | 'REJECT';

export interface BrokerDetails {
  officeName: string;
  address: string;
  registrationNumber: string;
  representativeName: string;
  contactName: string;
  contactPhone: string;
  serviceRegionCodes: string[];
}

export interface BrokerChecks {
  registration: boolean;
  officeIdentity: boolean;
  representative: boolean;
  operatingStatus: boolean;
}

export interface BrokerReview {
  decision: BrokerDecision;
  method: string;
  evidenceReferences: string[];
  checkedAt: string;
  validUntil: string | null;
  checks: BrokerChecks;
  reason: string;
}

export interface BrokerOffice {
  officeId: number;
  businessId: number;
  details: BrokerDetails;
  status: BrokerStatus;
  version: number;
  verification: (BrokerReview & { version: number; businessVersion: number }) | null;
  createdByAdminId: number | null;
  updatedByAdminId: number | null;
  createdAt: string;
  updatedAt: string;
  readiness: { listingReady: boolean; blockers: string[] };
  externalDisplayEnabled: boolean;
}

export interface BrokerAudit {
  auditId: number;
  actorAdminId: number | null;
  action: string;
  fromStatus: BrokerStatus | null;
  toStatus: BrokerStatus | null;
  officeVersion: number;
  review: (BrokerReview & { version: number; businessVersion: number }) | null;
  reason: string | null;
  createdAt: string;
}

const BASE = '/bm/broker-offices';

export const brokerKeys = {
  all: ['brokerOffices'] as const,
  lists: () => [...brokerKeys.all, 'list'] as const,
  list: (page: number, size: number) => [...brokerKeys.lists(), page, size] as const,
  detail: (id: number) => [...brokerKeys.all, 'detail', id] as const,
  audits: (id: number) => [...brokerKeys.all, 'audits', id] as const,
};

export function getBrokerOffices(page: number, size: number): Promise<PageOf<BrokerOffice>> {
  return request(BASE, { query: { page, size } });
}

export function getBrokerOffice(id: number): Promise<BrokerOffice> {
  return request(`${BASE}/${id}`);
}

export function getBrokerAudits(id: number): Promise<PageOf<BrokerAudit>> {
  return request(`${BASE}/${id}/audits`, { query: { page: 0, size: 50 } });
}

export function createBrokerOffice(
  clientRequestId: string,
  businessId: number,
  details: BrokerDetails,
): Promise<BrokerOffice> {
  return request(BASE, { method: 'POST', body: { clientRequestId, businessId, details } });
}

/** 정보를 고치면 이전 확인이 풀리고 작성 중(DRAFT)으로 돌아갑니다. */
export function updateBrokerOffice(
  id: number,
  version: number,
  details: BrokerDetails,
  reason: string,
): Promise<BrokerOffice> {
  return request(`${BASE}/${id}`, { method: 'PUT', body: { version, details, reason } });
}

export function changeBrokerStatus(
  id: number,
  version: number,
  status: BrokerStatus,
  reason: string,
): Promise<BrokerOffice> {
  return request(`${BASE}/${id}/status`, { method: 'PATCH', body: { version, status, reason } });
}

export function reviewBrokerOffice(
  id: number,
  version: number,
  businessVersion: number,
  review: BrokerReview,
): Promise<BrokerOffice> {
  return request(`${BASE}/${id}/reviews`, {
    method: 'POST',
    body: { version, businessVersion, ...review },
  });
}

export function deleteBrokerOffice(id: number, version: number, reason: string): Promise<null> {
  return request(`${BASE}/${id}`, { method: 'DELETE', body: { version, reason } });
}
