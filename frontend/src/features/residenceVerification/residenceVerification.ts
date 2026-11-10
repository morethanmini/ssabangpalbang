/**
 * 선택형 거주 인증(FE-038) 화면이 쓰는 타입·문구·상태 판단. 계약: docs/API.md "BE-075 거주 인증 신청·심사·배지",
 * "BE-074 영속 본인확인 흐름", docs/contracts/identity-residence-binding.md.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

export type ResidenceApplicationStatus =
  | 'SUBMITTED'
  | 'IN_REVIEW'
  | 'SUPPLEMENT_REQUESTED'
  | 'APPROVED'
  | 'REJECTED'
  | 'EXPIRED'
  | 'REVOKED'
  | 'CANCELED';

export type ResidenceDocumentType = 'MAIL' | 'BILL_CAPTURE';

export type ResidenceEndReason = 'EXPIRED' | 'MOVED_OUT' | 'REPLACED' | 'ADMIN_REVOKED';

export interface ResidenceApplication {
  applicationId: string;
  apartmentId: number;
  apartmentName: string | null;
  documentType: ResidenceDocumentType;
  status: ResidenceApplicationStatus | string;
  round: number;
  reasonCode: string | null;
  reasonMessage: string | null;
  supplementDueAt: string | null;
  submittedAt: string | null;
  decidedAt: string | null;
  approvedAt: string | null;
  validUntil: string | null;
  endedAt: string | null;
  endReason: ResidenceEndReason | string | null;
}

export interface ResidenceBadge {
  applicationId: string;
  apartmentId: number;
  apartmentName: string | null;
  approvedAt: string;
  validUntil: string;
}

export interface MyResidenceVerification {
  badge: ResidenceBadge | null;
  latest: ResidenceApplication | null;
}

export interface ResidenceUploadGrant {
  fileId: number;
  uploadUrl: string;
  method: string;
  requiredHeaders: Record<string, string>;
  expiresAt: string;
}

export interface IdentityVerificationCapabilities {
  availability: string;
  verificationEnabled: boolean;
  residencyVerificationEnabled: boolean;
  blockedReasons: string[];
}

export type IdentityVerificationMode = 'TEST' | 'LIVE';

export interface IdentityVerificationStart {
  requestId: string;
  identityVerificationId: string;
  storeId: string;
  channelKey: string;
  mode: IdentityVerificationMode | string;
  status: string;
  expiresAt: string;
}

export interface IdentityVerificationStatus {
  requestId: string;
  status: string;
  mode: IdentityVerificationMode | string;
  expiresAt: string;
  verifiedAt: string | null;
  claimed: boolean;
}

/**
 * 거주 인증 본인확인 동의 문구 버전. 서버 설정 `identity-verification.consent-version`과 같아야
 * 요청이 받아진다(다르면 400). 최종 문구·버전은 PM-025에서 정해지면 같이 바꾼다.
 */
export const RESIDENCY_CONSENT_VERSION = 'residency-2026-11';

/** 신청 한 번에 낼 수 있는 증빙 장수(서버 1~3). */
export const MAX_EVIDENCE_FILES = 3;
/** 서버가 받는 증빙 크기 상한(10MiB). */
export const MAX_EVIDENCE_BYTES = 10 * 1024 * 1024;
/** 본인확인 요청 유효 시간. 이 안에 신청을 내야 한다(서버 10분). */
export const IDENTITY_REQUEST_TTL_MS = 10 * 60 * 1000;

export const OPEN_STATUSES: readonly string[] = ['SUBMITTED', 'IN_REVIEW', 'SUPPLEMENT_REQUESTED'];

export function isOpenStatus(status: string | null | undefined): boolean {
  return status != null && OPEN_STATUSES.includes(status);
}

export interface EvidenceGuide {
  type: ResidenceDocumentType;
  title: string;
  description: string;
  /** 심사자가 알아볼 수 있어야 하는 정보. */
  keep: string[];
  /** 내기 전에 가려야 하는 정보. */
  hide: string[];
}

/** 증빙 종류별 안내(PM-010 대조 기준: 이름·주소·최근 3개월·발행기관). */
export const EVIDENCE_GUIDES: readonly EvidenceGuide[] = [
  {
    type: 'MAIL',
    title: '본인 이름으로 온 우편물',
    description: '최근 3개월 안에 이 단지 주소로 받은 우편물 사진',
    keep: ['받는 사람 이름', '단지 주소', '보낸 날짜·발행일', '보낸 기관'],
    hide: ['주민등록번호', '계좌·고객번호', '바코드·QR', '전화번호', '금액'],
  },
  {
    type: 'BILL_CAPTURE',
    title: '관리비·가스·전기 앱 화면',
    description: '최근 3개월 고지·청구 화면 캡처',
    keep: ['납부자 이름', '단지 주소', '청구 월', '앱·기관 이름'],
    hide: ['고객·계량기 번호', '계좌번호', '바코드·QR', '전화번호', '청구 금액'],
  },
];

export function evidenceGuide(type: ResidenceDocumentType): EvidenceGuide {
  return (
    EVIDENCE_GUIDES.find((guide) => guide.type === type) ?? (EVIDENCE_GUIDES[0] as EvidenceGuide)
  );
}

export function documentTypeLabel(type: string): string {
  return type === 'BILL_CAPTURE' ? '관리비·공과금 앱 화면' : '우편물';
}

/** 검토 범위와 한계(인수 조건: 공개 화면에 원본·실명·동호수가 안 나오고 한계를 설명한다). */
export const REVIEW_SCOPE_NOTES: readonly string[] = [
  '심사자는 이름·단지 주소·최근 3개월 발행·발행 기관 네 가지만 확인해요.',
  '리뷰에는 "거주 인증" 표시만 붙어요. 이름·동호수·증빙 사진은 어디에도 공개되지 않아요.',
  '증빙 원본은 심사가 끝나고 30일 뒤에 지워져요. 낸 뒤에는 앱에서 다시 볼 수 없어요.',
  '인증은 그 단지에 살았다는 확인일 뿐, 리뷰 내용이 맞는지 보증하지는 않아요.',
  '인증은 승인 뒤 1년 동안 유효해요. 다른 앱 아이디·비밀번호는 묻지 않아요.',
];

const SUPPLEMENT_OTHER = '심사자가 보완을 요청했어요.';
const REJECT_OTHER = '심사 기준에 맞지 않았어요.';

const SUPPLEMENT_REASON_LABELS: Record<string, string | undefined> = {
  UNREADABLE: '사진이 흐리거나 잘려서 알아보기 어려워요.',
  UNMASKED_SENSITIVE: '가려야 할 정보(주민번호·계좌번호 등)가 보여요.',
  MISSING_INFO: '이름·주소·발행일·발행 기관 중 빠진 정보가 있어요.',
  IDENTITY_REVERIFY: '본인확인을 한 번 더 해 주세요.',
  OTHER: SUPPLEMENT_OTHER,
};

const REJECT_REASON_LABELS: Record<string, string | undefined> = {
  NAME_MISMATCH: '증빙의 이름이 본인확인 이름과 달라요.',
  NAME_MISSING: '증빙에 이름이 보이지 않아요.',
  FAMILY_NAME: '가족 명의 증빙은 인정되지 않아요.',
  ADDRESS_MISMATCH: '증빙의 주소가 이 단지와 달라요.',
  OUTDATED: '최근 3개월 안에 발행된 증빙이 아니에요.',
  ISSUER_INVALID: '발행 기관을 확인할 수 없어요.',
  REUSE_SUSPECTED: '이미 쓰인 증빙으로 보여요.',
  OTHER: REJECT_OTHER,
};

export function supplementReasonLabel(code: string | null | undefined): string {
  return (code && SUPPLEMENT_REASON_LABELS[code]) || SUPPLEMENT_OTHER;
}

export function rejectReasonLabel(code: string | null | undefined): string {
  return (code && REJECT_REASON_LABELS[code]) || REJECT_OTHER;
}

export interface StatusPresentation {
  label: string;
  tone: 'neutral' | 'progress' | 'success' | 'warning' | 'danger';
  message: string;
}

function formatDay(iso: string | null | undefined): string | null {
  if (!iso) return null;
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  return `${date.getFullYear()}.${String(date.getMonth() + 1).padStart(2, '0')}.${String(
    date.getDate(),
  ).padStart(2, '0')}`;
}

export { formatDay as formatResidenceDate };

/** 신청 상태를 화면 문구로. 모르는 상태는 중립으로 둔다. */
export function presentStatus(application: ResidenceApplication): StatusPresentation {
  const due = formatDay(application.supplementDueAt);
  const until = formatDay(application.validUntil);
  switch (application.status) {
    case 'SUBMITTED':
      return {
        label: '심사 대기',
        tone: 'progress',
        message: '신청을 받았어요. 심사자가 확인하면 알림으로 알려 드려요.',
      };
    case 'IN_REVIEW':
      return {
        label: '심사 중',
        tone: 'progress',
        message: '심사자가 증빙을 확인하고 있어요.',
      };
    case 'SUPPLEMENT_REQUESTED':
      return {
        label: '보완 요청',
        tone: 'warning',
        message: `${supplementReasonLabel(application.reasonCode)}${
          due ? ` ${due}까지 다시 내지 않으면 신청이 취소돼요.` : ''
        }`,
      };
    case 'APPROVED':
      return {
        label: '인증됨',
        tone: 'success',
        message: until ? `${until}까지 거주 인증이 유효해요.` : '거주 인증이 승인됐어요.',
      };
    case 'REJECTED':
      return {
        label: '반려',
        tone: 'danger',
        message: `${rejectReasonLabel(application.reasonCode)} 증빙을 바꿔 새로 신청할 수 있어요.`,
      };
    case 'EXPIRED':
      return {
        label: '만료',
        tone: 'neutral',
        message: '인증 기간 1년이 지났어요. 계속 표시하려면 다시 인증해 주세요.',
      };
    case 'REVOKED':
      return revokedPresentation(application.endReason, application.reasonCode);
    case 'CANCELED':
      return {
        label: '취소됨',
        tone: 'neutral',
        message: '신청이 취소됐어요. 낸 증빙은 바로 지웠어요.',
      };
    default:
      return { label: '확인 중', tone: 'neutral', message: '상태를 확인하고 있어요.' };
  }
}

function revokedPresentation(
  endReason: string | null,
  reasonCode: string | null,
): StatusPresentation {
  switch (endReason) {
    case 'MOVED_OUT':
      return {
        label: '이사함',
        tone: 'neutral',
        message: '이사했다고 알려 주셔서 인증을 내렸어요. 이미 쓴 리뷰의 표시는 남아요.',
      };
    case 'REPLACED':
      return {
        label: '다른 단지로 변경',
        tone: 'neutral',
        message: '다른 단지 인증이 승인돼 이 인증은 끝났어요.',
      };
    case 'ADMIN_REVOKED':
      return {
        label: '인증 회수',
        tone: 'danger',
        message: `${rejectReasonLabel(reasonCode)} 심사자가 인증을 회수해 리뷰 표시도 내려갔어요.`,
      };
    default:
      return { label: '종료', tone: 'neutral', message: '거주 인증이 끝났어요.' };
  }
}

export interface AvailableActions {
  /** 새 신청(열린 신청이 없을 때). */
  canApply: boolean;
  canResubmit: boolean;
  /** 보완 재제출에 새 본인확인이 필요한지. */
  resubmitNeedsIdentity: boolean;
  canCancel: boolean;
  /** "이사했어요". */
  canMoveOut: boolean;
}

/** 내 상태에서 고를 수 있는 동작. 서버 규칙(열린 신청 1개, 보완 상태만 재제출 등)을 따른다. */
export function availableActions(mine: MyResidenceVerification): AvailableActions {
  const latest = mine.latest;
  const open = isOpenStatus(latest?.status);
  return {
    canApply: !open,
    canResubmit: latest?.status === 'SUPPLEMENT_REQUESTED',
    resubmitNeedsIdentity:
      latest?.status === 'SUPPLEMENT_REQUESTED' && latest.reasonCode === 'IDENTITY_REVERIFY',
    canCancel: open,
    canMoveOut: mine.badge !== null,
  };
}

/** 오류 코드를 사용자 문구로. 일반 리뷰는 막지 않는다는 점을 함께 알린다. */
export function residenceErrorMessage(code: string | undefined): string {
  switch (code) {
    case 'RESIDENCE_EVIDENCE_UNAVAILABLE':
    case 'IDENTITY_VERIFICATION_UNAVAILABLE':
    // 서버에서 기능을 꺼 두면 본인확인 경로 자체가 등록되지 않아 404가 온다.
    case 'RESOURCE_NOT_FOUND':
      return '거주 인증을 지금은 쓸 수 없어요. 잠시 뒤 다시 시도해 주세요. 일반 리뷰는 그대로 남길 수 있어요.';
    case 'RESIDENCE_APPLICATION_STATE_CONFLICT':
      return '이미 진행 중인 신청이 있거나 상태가 바뀌었어요. 화면을 새로 고쳐 확인해 주세요.';
    case 'IDENTITY_VERIFICATION_STATE_CONFLICT':
      return '본인확인 결과가 만료됐거나 이미 쓰였어요. 본인확인을 다시 해 주세요.';
    case 'IDENTITY_VERIFICATION_NOT_FOUND':
      return '본인확인 기록을 찾을 수 없어요. 본인확인을 다시 해 주세요.';
    case 'RESIDENCE_APPLICATION_NOT_FOUND':
      return '신청을 찾을 수 없어요. 화면을 새로 고쳐 확인해 주세요.';
    case 'EVIDENCE_TOO_LARGE':
      return '사진이 너무 커요(10MB 이하). 다른 사진으로 바꿔 주세요.';
    case 'EVIDENCE_FILE_MISSING':
      return '고른 사진이 기기에서 지워졌어요(저장 공간 부족 등). "바꾸기"로 사진을 다시 골라 주세요.';
    case 'EVIDENCE_PROCESS_FAILED':
      return '사진을 처리하지 못했어요. 다른 사진으로 바꿔 주세요.';
    case 'EVIDENCE_UPLOAD_FAILED':
      return '사진을 올리지 못했어요. 네트워크를 확인하고 다시 보내 주세요.';
    case 'NETWORK_ERROR':
      return '네트워크 연결을 확인해 주세요.';
    case 'INVALID_INPUT_VALUE':
      return '보낸 내용이 올바르지 않아요. 앱을 최신 버전으로 업데이트해 주세요.';
    default:
      return '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.';
  }
}

export type IdentityStepState =
  | { kind: 'idle' }
  | { kind: 'verified'; requestId: string; expiresAt: string }
  | { kind: 'failed'; message: string };

/** 본인확인 상태 응답을 화면 상태로. VERIFIED만 다음 단계로 넘어간다. */
export function identityStepFromStatus(status: IdentityVerificationStatus): IdentityStepState {
  if (status.status === 'VERIFIED' && !status.claimed) {
    return { kind: 'verified', requestId: status.requestId, expiresAt: status.expiresAt };
  }
  switch (status.status) {
    case 'PENDING':
      return { kind: 'failed', message: '본인확인이 끝나지 않았어요. 다시 시도해 주세요.' };
    case 'CANCELLED':
      return { kind: 'failed', message: '본인확인을 취소했어요. 원하면 다시 시작할 수 있어요.' };
    case 'EXPIRED':
      return { kind: 'failed', message: '본인확인 시간(10분)이 지났어요. 다시 해 주세요.' };
    case 'FAILED':
      return { kind: 'failed', message: '본인확인에 실패했어요. 정보를 확인하고 다시 해 주세요.' };
    default:
      return { kind: 'failed', message: '본인확인 결과를 확인하지 못했어요. 다시 해 주세요.' };
  }
}

/** 본인확인 결과가 아직 신청에 쓸 수 있는지(10분 기한). 여유 30초를 둔다. */
export function isIdentityUsable(expiresAt: string, now: number = Date.now()): boolean {
  const end = new Date(expiresAt).getTime();
  return Number.isFinite(end) && end - 30_000 > now;
}

/** 남은 시간을 "7분 12초"처럼. */
export function formatRemaining(expiresAt: string, now: number = Date.now()): string {
  const left = Math.max(0, Math.floor((new Date(expiresAt).getTime() - now) / 1000));
  const minutes = Math.floor(left / 60);
  const seconds = left % 60;
  return minutes > 0 ? `${minutes}분 ${seconds}초` : `${seconds}초`;
}
