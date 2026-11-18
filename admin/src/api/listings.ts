import { request } from './client';
import type { PageOf } from './partners';

/**
 * 관리자 매물 API(BE-050, FE-036). 경로 앞의 /api/v1/admin 은 client 가 붙입니다.
 * 사무소(officeId)와 원본 매물번호(sourceReference)는 등록 뒤 바꿀 수 없습니다.
 * 가격은 호가(실거래 아님)이고, 금액은 원 단위 정수입니다.
 */
export type TradeType = 'SALE' | 'JEONSE' | 'MONTHLY_RENT';
export type ListingStatus =
  'DRAFT' | 'PENDING_REVIEW' | 'ACTIVE' | 'NEEDS_CORRECTION' | 'REJECTED' | 'SUSPENDED';
export type ListingDecision = 'APPROVE' | 'NEEDS_CORRECTION' | 'REJECT';

export interface ListingContent {
  title: string;
  tradeType: TradeType | null;
  exclusiveArea: number | null;
  floorDescription: string | null;
  price: {
    saleWon: number | null;
    depositWon: number | null;
    monthlyRentWon: number | null;
  } | null;
  moveInDescription: string | null;
  confirmedOn: string | null;
  publicContact: string | null;
  photos: { materialReference: string; rightsEvidence: string }[];
  sourceEvidence: string | null;
  advertisingInformation: string | null;
}

export interface ListingDetails {
  apartmentId: number;
  content: ListingContent;
}

export interface ApartmentIdentity {
  id: number;
  complexCode: string | null;
  name: string;
  address: string | null;
  districtCode: string | null;
  fingerprint: string;
}

export interface ListingChecks {
  source: boolean;
  apartmentMapping: boolean;
  rights: boolean;
  pricing: boolean;
  requiredInformation: boolean;
  publicContact: boolean;
}

export interface ListingReview {
  decision: ListingDecision;
  checks: ListingChecks;
  evidenceReferences: string[];
  reason: string;
}

export interface Listing {
  listingId: number;
  officeId: number;
  businessId: number;
  sourceReference: string;
  details: ListingDetails;
  status: ListingStatus;
  version: number;
  detailsRevision: number;
  approvedDetailsRevision: number | null;
  apartment: ApartmentIdentity | null;
  businessVersion: number;
  officeVersion: number;
  createdByAdminId: number | null;
  updatedByAdminId: number | null;
  createdAt: string;
  updatedAt: string;
  readiness: { candidateEligible: boolean; blockers: string[] };
  priceType: string;
  externalDisplayEnabled: boolean;
  inquiryEnabled: boolean;
  lifecycle: ListingLifecycle;
  /** 삭제 → 거래완료 → 만료 → 재확인 필요 → 검수 status 순으로 서버가 계산 */
  effectiveState: ListingEffectiveState;
  deletedAt: string | null;
}

/** BE-052 운영 상태. 검수 status와 따로 관리합니다. */
export type ListingLifecycleState = 'AVAILABLE' | 'NEEDS_CONFIRMATION' | 'COMPLETED' | 'EXPIRED';
export type ListingLifecycleAction =
  | 'SET_DEADLINES'
  | 'REQUEST_CONFIRMATION'
  | 'RECONFIRM'
  | 'COMPLETE'
  | 'EXPIRE'
  | 'SUSPEND'
  | 'RESTORE';
export type ListingEffectiveState =
  ListingStatus | 'DELETED' | 'COMPLETED' | 'EXPIRED' | 'NEEDS_CONFIRMATION';

export interface ListingLifecycle {
  state: ListingLifecycleState;
  confirmationDueAt: string | null;
  expiresAt: string | null;
  lastConfirmedAt: string | null;
  evidenceReference: string | null;
  lastAction: ListingLifecycleAction | null;
  confirmationPending: boolean;
}

export interface ListingLifecycleCommand {
  action: ListingLifecycleAction;
  confirmationDueAt?: string;
  expiresAt?: string;
  /** YYYY-MM-DD, KST 오늘 이하 */
  confirmedOn?: string;
  evidenceReference?: string;
  reason: string;
}

export interface ListingAudit {
  auditId: number;
  actorAdminId: number | null;
  action: string;
  fromStatus: ListingStatus | null;
  toStatus: ListingStatus | null;
  listingVersion: number;
  detailsRevision: number | null;
  review: (ListingReview & { version: number }) | null;
  reason: string | null;
  createdAt: string;
}

export interface ListingFilter {
  status?: ListingStatus;
  tradeType?: TradeType;
  /** true면 삭제한 매물도 보여 줍니다(복구용) */
  includeDeleted?: boolean;
}

const BASE = '/bm/listings';

export const listingKeys = {
  all: ['listings'] as const,
  lists: () => [...listingKeys.all, 'list'] as const,
  list: (filter: ListingFilter, page: number, size: number) =>
    [...listingKeys.lists(), filter, page, size] as const,
  detail: (id: number) => [...listingKeys.all, 'detail', id] as const,
  audits: (id: number) => [...listingKeys.all, 'audits', id] as const,
  apartments: (keyword: string) => [...listingKeys.all, 'apartments', keyword] as const,
};

export function getListings(
  filter: ListingFilter,
  page: number,
  size: number,
): Promise<PageOf<Listing>> {
  return request(BASE, { query: { ...filter, page, size } });
}

export interface ListingApartmentOption {
  id: number;
  name: string;
  address: string | null;
  districtName: string | null;
}

/** 매물 연결용 서울 단지 검색(BM 권한, 최대 20건) */
export function searchListingApartments(keyword: string): Promise<ListingApartmentOption[]> {
  return request(`${BASE}/apartments`, { query: { keyword } });
}

export function getListing(id: number): Promise<Listing> {
  return request(`${BASE}/${id}`);
}

export function getListingAudits(id: number): Promise<PageOf<ListingAudit>> {
  return request(`${BASE}/${id}/audits`, { query: { page: 0, size: 50 } });
}

export function createListing(
  clientRequestId: string,
  officeId: number,
  sourceReference: string,
  details: ListingDetails,
): Promise<Listing> {
  return request(BASE, {
    method: 'POST',
    body: { clientRequestId, officeId, sourceReference, details },
  });
}

/** 상세를 고치면 승인이 풀리고 작성 중(DRAFT)으로 돌아갑니다. */
export function updateListing(
  id: number,
  version: number,
  details: ListingDetails,
  reason: string,
): Promise<Listing> {
  return request(`${BASE}/${id}`, { method: 'PUT', body: { version, details, reason } });
}

export function changeListingStatus(
  id: number,
  version: number,
  status: ListingStatus,
  reason: string,
): Promise<Listing> {
  return request(`${BASE}/${id}/status`, { method: 'PATCH', body: { version, status, reason } });
}

/** 매물·업체·사무소 version 과 단지 fingerprint 가 지금과 다르면 서버가 409 로 거절합니다. */
export function reviewListing(listing: Listing, review: ListingReview): Promise<Listing> {
  return request(`${BASE}/${listing.listingId}/reviews`, {
    method: 'POST',
    body: {
      version: listing.version,
      businessVersion: listing.businessVersion,
      officeVersion: listing.officeVersion,
      apartmentFingerprint: listing.apartment?.fingerprint,
      ...review,
    },
  });
}

/** 재확인·기한·거래완료·만료·복구(BE-052). 삭제한 매물은 RESTORE만 됩니다. */
export function runListingLifecycle(
  id: number,
  version: number,
  command: ListingLifecycleCommand,
): Promise<Listing> {
  return request(`${BASE}/${id}/lifecycle`, { method: 'POST', body: { version, ...command } });
}

export function deleteListing(id: number, version: number, reason: string): Promise<null> {
  return request(`${BASE}/${id}`, { method: 'DELETE', body: { version, reason } });
}
