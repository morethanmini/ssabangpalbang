import { ApiError, request } from '@/api/client';

import {
  DOCUMENT_TYPES,
  END_REASONS,
  RESIDENCE_STATUSES,
  VISIT_ACTIONS,
  VISIT_SOURCES,
  type EvidenceViewUrl,
  type MatchChecks,
  type RejectReason,
  type ResidenceApplication,
  type ResidenceDetail,
  type ResidenceListItem,
  type ResidencePage,
  type ResidenceStatus,
  type SupplementReason,
  type VisitAction,
  type VisitCertification,
} from './types';

/**
 * 거주 증빙 심사(BE-075)·증빙 원본 열람(INF-007)·확인된 이름(BE-074)·임장 인증 보정(BE-073) 호출.
 * 응답은 화면에 쓰기 전에 모양을 검사하고, 어긋나면 화면을 깨지 않고 502 ApiError 로 바꿉니다.
 * 원본 URL·이름은 조회 캐시에 남지 않도록 mutation(gcTime 0)으로만 부르고, 화면을 닫으면 버립니다.
 */
const APPLICATIONS = '/review/residence-applications';

const invalid = () => new ApiError(502, null, '심사 응답을 확인할 수 없어요. 다시 불러와 주세요.');

function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw invalid();
  return value as Record<string, unknown>;
}
function list(value: unknown): unknown[] {
  if (!Array.isArray(value)) throw invalid();
  return value;
}
function id(value: unknown): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 1) throw invalid();
  return value;
}
function count(value: unknown): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 0) throw invalid();
  return value;
}
function text(value: unknown): string {
  if (typeof value !== 'string') throw invalid();
  return value;
}
function nullableText(value: unknown): string | null {
  return value == null ? null : text(value);
}
function nullableId(value: unknown): number | null {
  return value == null ? null : id(value);
}
function bool(value: unknown): boolean {
  if (typeof value !== 'boolean') throw invalid();
  return value;
}
function nullableBool(value: unknown): boolean | null {
  return value == null ? null : bool(value);
}
function oneOf<T extends string>(values: readonly T[], value: unknown): T {
  if (typeof value !== 'string' || !(values as readonly string[]).includes(value)) throw invalid();
  return value as T;
}

export function parseApplication(raw: unknown): ResidenceApplication {
  const o = object(raw);
  return {
    applicationId: text(o.applicationId),
    apartmentId: id(o.apartmentId),
    apartmentName: nullableText(o.apartmentName),
    documentType: oneOf(DOCUMENT_TYPES, o.documentType),
    status: oneOf(RESIDENCE_STATUSES, o.status),
    round: id(o.round),
    reasonCode: nullableText(o.reasonCode),
    reasonMessage: nullableText(o.reasonMessage),
    supplementDueAt: nullableText(o.supplementDueAt),
    submittedAt: nullableText(o.submittedAt),
    decidedAt: nullableText(o.decidedAt),
    approvedAt: nullableText(o.approvedAt),
    validUntil: nullableText(o.validUntil),
    endedAt: nullableText(o.endedAt),
    endReason: o.endReason == null ? null : oneOf(END_REASONS, o.endReason),
  };
}

export function parseListItem(raw: unknown): ResidenceListItem {
  const o = object(raw);
  return {
    applicationId: text(o.applicationId),
    memberId: id(o.memberId),
    nickname: nullableText(o.nickname),
    apartmentId: id(o.apartmentId),
    apartmentName: nullableText(o.apartmentName),
    documentType: oneOf(DOCUMENT_TYPES, o.documentType),
    status: oneOf(RESIDENCE_STATUSES, o.status),
    round: id(o.round),
    submittedAt: nullableText(o.submittedAt),
    reviewerAdminId: nullableId(o.reviewerAdminId),
  };
}

export function parsePage(raw: unknown): ResidencePage {
  const o = object(raw);
  return {
    content: list(o.content).map(parseListItem),
    totalElements: count(o.totalElements),
    page: count(o.page),
    size: id(o.size),
  };
}

export function parseDetail(raw: unknown): ResidenceDetail {
  const o = object(raw);
  return {
    application: parseApplication(o.application),
    memberId: id(o.memberId),
    nickname: nullableText(o.nickname),
    memberActive: bool(o.memberActive),
    apartmentAddress: nullableText(o.apartmentAddress),
    identityVerificationRequestId: nullableText(o.identityVerificationRequestId),
    identityLinked: bool(o.identityLinked),
    reviewerAdminId: nullableId(o.reviewerAdminId),
    checks: {
      nameMatched: nullableBool(o.nameMatched),
      addressMatched: nullableBool(o.addressMatched),
      recentIssued: nullableBool(o.recentIssued),
      issuerVerified: nullableBool(o.issuerVerified),
    },
    files: list(o.files).map((value) => {
      const f = object(value);
      return { fileId: id(f.fileId), round: id(f.round), viewable: bool(f.viewable) };
    }),
    events: list(o.events).map((value) => {
      const e = object(value);
      return {
        action: text(e.action),
        adminId: nullableId(e.adminId),
        reasonCode: nullableText(e.reasonCode),
        createdAt: nullableText(e.createdAt),
      };
    }),
  };
}

/** 서명 URL 은 https 만 받습니다. 다른 스킴(javascript: 등)은 이미지 주소로 쓰지 않습니다. */
export function parseViewUrl(raw: unknown): EvidenceViewUrl {
  const o = object(raw);
  const viewUrl = text(o.viewUrl);
  if (!viewUrl.startsWith('https://')) throw invalid();
  return { fileId: id(o.fileId), viewUrl, expiresAt: nullableText(o.expiresAt) };
}

export function parseVisitCertification(raw: unknown): VisitCertification {
  const o = object(raw);
  return {
    memberId: id(o.memberId),
    apartmentId: id(o.apartmentId),
    certified: bool(o.certified),
    source: oneOf(VISIT_SOURCES, o.source),
    participated: bool(o.participated),
    participations: list(o.participations).map((value) => {
      const p = object(value);
      return {
        fieldSessionId: id(p.fieldSessionId),
        studyId: id(p.studyId),
        startedAt: nullableText(p.startedAt),
        endedAt: nullableText(p.endedAt),
        endReason: nullableText(p.endReason),
        stayDurationSec: p.stayDurationSec == null ? null : count(p.stayDurationSec),
      };
    }),
    overrides: list(o.overrides).map((value) => {
      const h = object(value);
      return {
        overrideId: id(h.overrideId),
        action: oneOf(VISIT_ACTIONS, h.action),
        reason: text(h.reason),
        adminLoginId: nullableText(h.adminLoginId),
        createdAt: nullableText(h.createdAt),
      };
    }),
    changed: bool(o.changed),
  };
}

export const verificationKeys = {
  all: ['admin', 'verifications'] as const,
  residenceLists: () => [...verificationKeys.all, 'residence', 'list'] as const,
  residenceList: (status: ResidenceStatus | null, page: number) =>
    [...verificationKeys.residenceLists(), status ?? 'OPEN', page] as const,
  residenceDetail: (applicationId: string) =>
    [...verificationKeys.all, 'residence', 'detail', applicationId] as const,
  visit: (memberId: number, apartmentId: number) =>
    [...verificationKeys.all, 'visit', memberId, apartmentId] as const,
};

export const RESIDENCE_PAGE_SIZE = 20;

/** status 가 null 이면 서버가 열린 신청(제출·심사 중·보완 요청)을 오래 기다린 순으로 줍니다. */
export async function listApplications(
  status: ResidenceStatus | null,
  page: number,
  signal?: AbortSignal,
) {
  return parsePage(
    await request<unknown>(APPLICATIONS, {
      query: { status, page, size: RESIDENCE_PAGE_SIZE },
      signal,
    }),
  );
}

export async function getApplication(applicationId: string, signal?: AbortSignal) {
  return parseDetail(await request<unknown>(`${APPLICATIONS}/${applicationId}`, { signal }));
}

async function decide(applicationId: string, action: string, body?: unknown) {
  return parseDetail(
    await request<unknown>(`${APPLICATIONS}/${applicationId}/${action}`, {
      method: 'POST',
      body,
    }),
  );
}

export const startReview = (applicationId: string) => decide(applicationId, 'start-review');

export const requestSupplement = (
  applicationId: string,
  body: { reasonCode: SupplementReason; message?: string },
) => decide(applicationId, 'request-supplement', body);

export const approveApplication = (applicationId: string, body: MatchChecks) =>
  decide(applicationId, 'approve', body);

export const rejectApplication = (
  applicationId: string,
  body: { reasonCode: RejectReason; message?: string } & Partial<MatchChecks>,
) => decide(applicationId, 'reject', body);

export const revokeApplication = (
  applicationId: string,
  body: { reasonCode: RejectReason; message?: string },
) => decide(applicationId, 'revoke', body);

/** 5분짜리 원본 열람 URL. 부를 때마다 서버 열람 기록이 남습니다. */
export async function issueEvidenceViewUrl(fileId: number) {
  return parseViewUrl(
    await request<unknown>(`/review/residence-evidence-files/${fileId}/view-url`, {
      method: 'POST',
    }),
  );
}

/** 본인확인으로 확인된 이름. 부를 때마다 서버 열람 기록이 남습니다. */
export async function revealVerifiedName(identityVerificationRequestId: string) {
  const o = object(
    await request<unknown>(
      `/review/identity-verifications/${identityVerificationRequestId}/verified-name`,
      { method: 'POST' },
    ),
  );
  return text(o.name);
}

export async function getVisitCertification(
  memberId: number,
  apartmentId: number,
  signal?: AbortSignal,
) {
  return parseVisitCertification(
    await request<unknown>('/review/visit-certifications', {
      query: { memberId, apartmentId },
      signal,
    }),
  );
}

export async function overrideVisitCertification(body: {
  memberId: number;
  apartmentId: number;
  action: VisitAction;
  reason: string;
}) {
  return parseVisitCertification(
    await request<unknown>('/review/visit-certifications/overrides', { method: 'POST', body }),
  );
}
