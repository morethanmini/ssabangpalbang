import { EMPTY_LABEL } from '@/utils/format';

import { SUPPLEMENT_REASONS } from './types';
import type {
  DocumentType,
  EndReason,
  MatchChecks,
  RejectReason,
  ResidenceDetail,
  ResidenceStatus,
  SupplementReason,
  VisitAction,
  VisitSource,
} from './types';

/** 화면 문구·버튼 조건. JSX 없이 순수 데이터만 다뤄 단위 테스트가 가능합니다. */
export const STATUS_LABEL: Record<ResidenceStatus, string> = {
  SUBMITTED: '제출됨',
  IN_REVIEW: '심사 중',
  SUPPLEMENT_REQUESTED: '보완 요청',
  APPROVED: '승인',
  REJECTED: '반려',
  EXPIRED: '만료',
  REVOKED: '회수',
  CANCELED: '취소',
};

export const STATUS_COLOR: Record<ResidenceStatus, string> = {
  SUBMITTED: 'blue',
  IN_REVIEW: 'processing',
  SUPPLEMENT_REQUESTED: 'orange',
  APPROVED: 'green',
  REJECTED: 'red',
  EXPIRED: 'default',
  REVOKED: 'volcano',
  CANCELED: 'default',
};

export const DOCUMENT_LABEL: Record<DocumentType, string> = {
  MAIL: '우편물 사진',
  BILL_CAPTURE: '관리비·공과금 고지 캡처',
};

export const SUPPLEMENT_REASON_LABEL: Record<SupplementReason, string> = {
  UNREADABLE: '글자를 알아볼 수 없음',
  UNMASKED_SENSITIVE: '민감 정보를 가리지 않음',
  MISSING_INFO: '필요한 정보가 없음',
  IDENTITY_REVERIFY: '본인확인 다시 받기',
  OTHER: '기타',
};

export const REJECT_REASON_LABEL: Record<RejectReason, string> = {
  NAME_MISMATCH: '이름 불일치',
  NAME_MISSING: '이름 없음',
  FAMILY_NAME: '가족 명의',
  ADDRESS_MISMATCH: '주소 불일치',
  OUTDATED: '최근 3개월 밖',
  ISSUER_INVALID: '발행기관 확인 불가',
  REUSE_SUSPECTED: '재사용·위변조 의심',
  OTHER: '기타',
};

export const END_REASON_LABEL: Record<EndReason, string> = {
  EXPIRED: '유효 기간 끝',
  MOVED_OUT: '이사(본인)',
  REPLACED: '새 승인으로 교체',
  ADMIN_REVOKED: '심사자 회수',
};

export const EVENT_ACTION_LABEL: Record<string, string> = {
  SUBMITTED: '제출',
  RESUBMITTED: '재제출',
  REVIEW_STARTED: '심사 시작',
  SUPPLEMENT_REQUESTED: '보완 요청',
  APPROVED: '승인',
  REJECTED: '반려',
  CANCELED: '취소',
  REVOKED: '회수',
  EXPIRED: '만료',
};

export const VISIT_SOURCE_LABEL: Record<VisitSource, string> = {
  PARTICIPATION: '실제 참여 기록',
  NONE: '참여 기록 없음',
  ADMIN_GRANT: '관리자 인정',
  ADMIN_REVOKE: '관리자 회수',
};

export const VISIT_ACTION_LABEL: Record<VisitAction, string> = {
  GRANT: '인정',
  REVOKE: '회수',
  CLEAR: '보정 해제(참여 기록대로)',
};

export const MATCH_LABEL: Record<keyof MatchChecks, string> = {
  nameMatched: '확인된 이름 = 수취인·고객명',
  addressMatched: '이 단지 주소',
  recentIssued: '최근 3개월 안 발급·청구',
  issuerVerified: '발행기관 확인',
};

export const MATCH_KEYS = Object.keys(MATCH_LABEL) as (keyof MatchChecks)[];

/** 사유 코드는 보완·반려·회수·끝난 이유가 한 칸에 섞여 오므로 아는 표에서 찾고, 모르면 코드 그대로. */
export function reasonLabel(code: string | null): string {
  if (!code) return EMPTY_LABEL;
  return (
    (SUPPLEMENT_REASON_LABEL as Record<string, string>)[code] ??
    (REJECT_REASON_LABEL as Record<string, string>)[code] ??
    (END_REASON_LABEL as Record<string, string>)[code] ??
    code
  );
}

const DECIDABLE: readonly ResidenceStatus[] = ['SUBMITTED', 'IN_REVIEW'];

export interface ResidenceActions {
  /** 제출됨이면 "심사 시작", 남이 맡은 심사 중이면 "내가 맡기" */
  startReview: 'start' | 'takeOver' | null;
  /** 보완 요청·반려 */
  decide: boolean;
  approve: boolean;
  /** 승인 이력이 있고 아직 심사자 회수 전(만료·이사·교체 뒤에도 작성 당시 표시를 없애려고 회수 가능) */
  revoke: boolean;
  /** 승인 버튼이 꺼진 이유(켜져 있으면 null) */
  approveBlockedReason: string | null;
}

/** 서버 ResidenceApplicationService 의 상태 검사와 같은 기준. 서버가 최종 판단하고 화면은 버튼만 고릅니다. */
export function residenceActions(
  detail: ResidenceDetail,
  checks: MatchChecks,
  myAdminId: number | null,
): ResidenceActions {
  const { status, approvedAt, endReason } = detail.application;
  const decidable = DECIDABLE.includes(status) && detail.memberActive;
  let startReview: ResidenceActions['startReview'] = null;
  if (DECIDABLE.includes(status) && detail.memberActive) {
    if (status === 'SUBMITTED') startReview = 'start';
    else if (detail.reviewerAdminId !== myAdminId) startReview = 'takeOver';
  }
  let approveBlockedReason: string | null = null;
  if (!decidable) approveBlockedReason = '지금 상태에서는 결정할 수 없어요.';
  else if (!detail.identityLinked)
    approveBlockedReason =
      '본인확인 연결이 없어 승인할 수 없어요. "본인확인 다시 받기"로 보완을 요청해 주세요.';
  else if (!allMatched(checks))
    approveBlockedReason = '대조 4항목을 모두 확인해야 승인할 수 있어요.';
  return {
    startReview,
    decide: decidable,
    approve: approveBlockedReason === null,
    revoke: approvedAt !== null && endReason !== 'ADMIN_REVOKED',
    approveBlockedReason,
  };
}

export function allMatched(checks: MatchChecks): boolean {
  return MATCH_KEYS.every((key) => checks[key]);
}

/** 상세에 저장된 대조 결과(null 은 미확인)를 체크 상태로. */
export function initialChecks(detail: ResidenceDetail): MatchChecks {
  return {
    nameMatched: detail.checks.nameMatched === true,
    addressMatched: detail.checks.addressMatched === true,
    recentIssued: detail.checks.recentIssued === true,
    issuerVerified: detail.checks.issuerVerified === true,
  };
}

/** 반려 때 보낼 대조 결과. 저장된 값이 없고(null) 체크도 안 한 항목은 빼서 "불일치"가 아니라 미확인으로 남겨요. */
export function rejectChecks(detail: ResidenceDetail, checks: MatchChecks): Partial<MatchChecks> {
  return Object.fromEntries(
    MATCH_KEYS.filter((key) => checks[key] || detail.checks[key] !== null).map((key) => [
      key,
      checks[key],
    ]),
  );
}

/** 본인확인이 붙어 있으면 "본인확인 다시 받기" 보완은 서버가 409로 막아요(새 본인확인을 받을 수 없어 재제출이 막힘). */
export function supplementReasonsFor(detail: ResidenceDetail): SupplementReason[] {
  return SUPPLEMENT_REASONS.filter(
    (reason) => !(detail.identityLinked && reason === 'IDENTITY_REVERIFY'),
  );
}

/** 심사자가 먼저 봐야 할 것(누락·의심·막힘). */
export function residenceWarnings(detail: ResidenceDetail): string[] {
  const warnings: string[] = [];
  if (!detail.memberActive)
    warnings.push('탈퇴 유예 중인 회원이에요. 심사 결정을 할 수 없고 리뷰 표시도 내려가 있어요.');
  if (!detail.identityLinked)
    warnings.push(
      '본인확인 연결이 없어요(복원 등으로 행이 사라짐). 승인하지 말고 "본인확인 다시 받기"로 보완을 요청하세요.',
    );
  const current = detail.files.filter((file) => file.round === detail.application.round);
  if (current.length === 0) warnings.push('이번 회차에 제출된 증빙 파일이 없어요.');
  else if (current.every((file) => !file.viewable))
    warnings.push('이번 회차 증빙 원본이 모두 파기돼 열 수 없어요.');
  if (detail.application.round > 1)
    warnings.push(`보완 재제출 ${detail.application.round}회차예요. 이전 사유를 같이 확인하세요.`);
  return warnings;
}

const DAY_MS = 24 * 60 * 60 * 1000;

/** 제출 뒤 지난 날 수(달력 기준, 내림). 응답 목표는 영업일 3일(PM-010). */
export function waitingDays(submittedAt: string | null, now: Date = new Date()): number | null {
  if (!submittedAt) return null;
  const time = new Date(submittedAt).getTime();
  if (Number.isNaN(time)) return null;
  return Math.max(0, Math.floor((now.getTime() - time) / DAY_MS));
}

export const OPEN_STATUSES: readonly ResidenceStatus[] = [
  'SUBMITTED',
  'IN_REVIEW',
  'SUPPLEMENT_REQUESTED',
];

/** 서버 오류 코드별 문구(describeApiError overrides). */
export const VERIFICATION_ERROR_COPY: Record<string, string> = {
  RESIDENCE_EVIDENCE_UNAVAILABLE:
    '거주 인증 기능이 이 서버에서 꺼져 있어요. 운영 공개 전에는 심사할 수 없어요.',
  IDENTITY_VERIFICATION_UNAVAILABLE: '본인확인 저장소가 꺼져 있어 거주 인증 심사를 할 수 없어요.',
  RESIDENCE_EVIDENCE_REVIEWER_REQUIRED:
    '지정된 거주 증빙 심사자만 열 수 있어요. 지정이 필요하면 운영 담당자에게 요청해 주세요.',
  RESIDENCE_APPLICATION_STATE_CONFLICT:
    '지금 상태에서는 처리할 수 없어요. 다른 심사자가 먼저 처리했을 수 있으니 새로 불러온 내용을 확인해 주세요.',
  RESIDENCE_APPLICATION_NOT_FOUND: '신청을 찾을 수 없어요.',
  RESIDENCE_EVIDENCE_NOT_FOUND: '열 수 있는 증빙 원본이 없어요(파기됐거나 보존 기한이 지났어요).',
  IDENTITY_VERIFICATION_NOT_FOUND:
    '확인된 이름을 볼 수 없어요(보존 기한이 지났거나 연결이 없어요).',
  IDENTITY_VERIFICATION_STATE_CONFLICT: '본인확인 결과를 지금 쓸 수 없어요.',
  MEMBER_NOT_FOUND: '회원을 찾을 수 없어요.',
  APARTMENT_NOT_FOUND: '아파트를 찾을 수 없어요.',
};

/** 기능 꺼짐(503)·지정 심사자 아님(403)은 다시 시도해도 같아서 따로 안내합니다. */
export const BLOCKING_CODES = [
  'RESIDENCE_EVIDENCE_UNAVAILABLE',
  'IDENTITY_VERIFICATION_UNAVAILABLE',
  'RESIDENCE_EVIDENCE_REVIEWER_REQUIRED',
] as const;
