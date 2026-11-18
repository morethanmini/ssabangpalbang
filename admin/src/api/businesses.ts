import { request } from './client';

/**
 * 관리자 계약 사업자 API(BE-039, FE-036). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * 수정·상태 변경·삭제는 상세에서 받은 version 을 보내고, 오래되면 서버가 409 로 거절합니다.
 */
export type BusinessType =
  'DEVELOPER_ADVERTISER' | 'MOVING_PARTNER' | 'INTERIOR_PARTNER' | 'REAL_ESTATE_BROKER';
export type BusinessStatus = 'DRAFT' | 'PENDING_REVIEW' | 'ACTIVE' | 'SUSPENDED' | 'EXPIRED';

export interface BusinessDetails {
  businessType: BusinessType;
  businessName: string;
  businessRegistrationNumber: string | null;
  contactName: string;
  contactPhone: string;
  contactEmail: string | null;
}

export interface Business {
  businessId: number;
  details: BusinessDetails;
  version: number;
  status: BusinessStatus;
  displayEligible: boolean;
  createdByAdminId: number | null;
  updatedByAdminId: number | null;
  legacyActorHistory: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface BusinessList {
  items: Business[];
  page: number;
  size: number;
  totalElements: number;
  hasNext: boolean;
}

export interface BusinessAudit {
  auditId: number;
  actorAdminId: number | null;
  action: string;
  fromStatus: BusinessStatus | null;
  toStatus: BusinessStatus | null;
  businessVersion: number | null;
  reason: string | null;
  createdAt: string;
}

export interface BusinessAuditList extends Omit<BusinessList, 'items'> {
  items: BusinessAudit[];
}

/** 삭제되지 않은 연결 콘텐츠 수 */
export interface BusinessLinks {
  campaigns: number;
  partnerProfiles: number;
  brokerOffices: number;
  listings: number;
}

const BASE = '/bm/businesses';

export const businessKeys = {
  all: ['businesses'] as const,
  lists: () => [...businessKeys.all, 'list'] as const,
  list: (page: number, size: number, types: readonly BusinessType[] = []) =>
    [...businessKeys.lists(), page, size, types] as const,
  detail: (id: number) => [...businessKeys.all, 'detail', id] as const,
  audits: (id: number) => [...businessKeys.all, 'audits', id] as const,
  links: (id: number) => [...businessKeys.all, 'links', id] as const,
};

/** types 를 주면 그 유형만 돌려줍니다(화면에서 업체를 고를 때 최근 100개 제한에 다른 유형이 끼지 않게). */
export function getBusinesses(
  page: number,
  size: number,
  types: readonly BusinessType[] = [],
): Promise<BusinessList> {
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  types.forEach((type) => query.append('type', type));
  return request(`${BASE}?${query}`);
}

export function getBusiness(id: number): Promise<Business> {
  return request(`${BASE}/${id}`);
}

export function getBusinessAudits(id: number): Promise<BusinessAuditList> {
  return request(`${BASE}/${id}/audits`, { query: { page: 0, size: 50 } });
}

export function getBusinessLinks(id: number): Promise<BusinessLinks> {
  return request(`${BASE}/${id}/links`);
}

/** 같은 등록의 재시도에는 같은 clientRequestId 를 보냅니다(서버가 200 으로 처음 결과를 돌려줌). */
export function createBusiness(
  clientRequestId: string,
  details: BusinessDetails,
): Promise<Business> {
  return request(BASE, { method: 'POST', body: { clientRequestId, details } });
}

export function updateBusiness(
  id: number,
  version: number,
  details: BusinessDetails,
): Promise<Business> {
  return request(`${BASE}/${id}`, { method: 'PUT', body: { version, details } });
}

export function changeBusinessStatus(
  id: number,
  version: number,
  status: BusinessStatus,
  reason: string,
): Promise<Business> {
  return request(`${BASE}/${id}/status`, { method: 'PATCH', body: { version, status, reason } });
}

export function deleteBusiness(id: number, version: number, reason: string): Promise<null> {
  return request(`${BASE}/${id}`, { method: 'DELETE', body: { version, reason } });
}
