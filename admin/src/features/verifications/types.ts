/**
 * 거주 증빙 심사(BE-075)·임장 인증 보정(BE-073) 관리자 응답 모양.
 * 값 목록은 서버 enum(ResidenceApplicationTypes, VisitCertificationRules)과 같습니다.
 */
export const RESIDENCE_STATUSES = [
  'SUBMITTED',
  'IN_REVIEW',
  'SUPPLEMENT_REQUESTED',
  'APPROVED',
  'REJECTED',
  'EXPIRED',
  'REVOKED',
  'CANCELED',
] as const;
export type ResidenceStatus = (typeof RESIDENCE_STATUSES)[number];

export const DOCUMENT_TYPES = ['MAIL', 'BILL_CAPTURE'] as const;
export type DocumentType = (typeof DOCUMENT_TYPES)[number];

export const SUPPLEMENT_REASONS = [
  'UNREADABLE',
  'UNMASKED_SENSITIVE',
  'MISSING_INFO',
  'IDENTITY_REVERIFY',
  'OTHER',
] as const;
export type SupplementReason = (typeof SUPPLEMENT_REASONS)[number];

export const REJECT_REASONS = [
  'NAME_MISMATCH',
  'NAME_MISSING',
  'FAMILY_NAME',
  'ADDRESS_MISMATCH',
  'OUTDATED',
  'ISSUER_INVALID',
  'REUSE_SUSPECTED',
  'OTHER',
] as const;
export type RejectReason = (typeof REJECT_REASONS)[number];

export const END_REASONS = ['EXPIRED', 'MOVED_OUT', 'REPLACED', 'ADMIN_REVOKED'] as const;
export type EndReason = (typeof END_REASONS)[number];

export interface ResidenceApplication {
  applicationId: string;
  apartmentId: number;
  apartmentName: string | null;
  documentType: DocumentType;
  status: ResidenceStatus;
  round: number;
  reasonCode: string | null;
  reasonMessage: string | null;
  supplementDueAt: string | null;
  submittedAt: string | null;
  decidedAt: string | null;
  approvedAt: string | null;
  validUntil: string | null;
  endedAt: string | null;
  endReason: EndReason | null;
}

export interface ResidenceListItem {
  applicationId: string;
  memberId: number;
  nickname: string | null;
  apartmentId: number;
  apartmentName: string | null;
  documentType: DocumentType;
  status: ResidenceStatus;
  round: number;
  submittedAt: string | null;
  reviewerAdminId: number | null;
}

export interface ResidencePage {
  content: ResidenceListItem[];
  totalElements: number;
  page: number;
  size: number;
}

/** viewable 이 false 면 파기됐거나 파기 시각이 지나 원본을 열 수 없습니다. */
export interface EvidenceFile {
  fileId: number;
  round: number;
  viewable: boolean;
}

export interface ResidenceEvent {
  action: string;
  adminId: number | null;
  reasonCode: string | null;
  createdAt: string | null;
}

/** 대조 4항목(PM-010): 이름·주소·최근 3개월 발급·발행기관 */
export interface MatchChecks {
  nameMatched: boolean;
  addressMatched: boolean;
  recentIssued: boolean;
  issuerVerified: boolean;
}

export interface ResidenceDetail {
  application: ResidenceApplication;
  memberId: number;
  nickname: string | null;
  memberActive: boolean;
  apartmentAddress: string | null;
  identityVerificationRequestId: string | null;
  identityLinked: boolean;
  reviewerAdminId: number | null;
  /** 아직 대조하지 않았으면 null */
  checks: { [K in keyof MatchChecks]: boolean | null };
  files: EvidenceFile[];
  events: ResidenceEvent[];
}

export interface EvidenceViewUrl {
  fileId: number;
  viewUrl: string;
  expiresAt: string | null;
}

export const VISIT_SOURCES = ['PARTICIPATION', 'NONE', 'ADMIN_GRANT', 'ADMIN_REVOKE'] as const;
export type VisitSource = (typeof VISIT_SOURCES)[number];

export const VISIT_ACTIONS = ['GRANT', 'REVOKE', 'CLEAR'] as const;
export type VisitAction = (typeof VISIT_ACTIONS)[number];

export interface VisitParticipation {
  fieldSessionId: number;
  studyId: number;
  startedAt: string | null;
  endedAt: string | null;
  endReason: string | null;
  stayDurationSec: number | null;
}

export interface VisitOverride {
  overrideId: number;
  action: VisitAction;
  reason: string;
  adminLoginId: string | null;
  createdAt: string | null;
}

export interface VisitCertification {
  memberId: number;
  apartmentId: number;
  certified: boolean;
  source: VisitSource;
  participated: boolean;
  participations: VisitParticipation[];
  overrides: VisitOverride[];
  /** 이번 보정 요청으로 새 이력이 생겼는지(같은 동작 재전송·조회는 false) */
  changed: boolean;
}
