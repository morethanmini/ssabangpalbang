import type {
  PartnerDecision,
  PartnerDetails,
  PartnerServiceType,
  PartnerStatus,
  PriceMode,
} from '@/api/partners';
import { instantToSeoulInput, seoulInputToInstant } from '@/pages/bm/ads/campaignModel';

export const SERVICE_TYPE_LABELS: Record<PartnerServiceType, string> = {
  MOVING_PARTNER: '이사',
  INTERIOR_PARTNER: '인테리어',
};

export const PARTNER_STATUS_LABELS: Record<PartnerStatus, string> = {
  DRAFT: '작성 중',
  PENDING_REVIEW: '검수 대기',
  ACTIVE: '승인',
  NEEDS_CORRECTION: '보완 필요',
  REJECTED: '반려',
  SUSPENDED: '중지',
  EXPIRED: '만료',
};

export const PARTNER_STATUS_COLORS: Record<PartnerStatus, string> = {
  DRAFT: 'default',
  PENDING_REVIEW: 'processing',
  ACTIVE: 'success',
  NEEDS_CORRECTION: 'warning',
  REJECTED: 'error',
  SUSPENDED: 'warning',
  EXPIRED: 'default',
};

export const PARTNER_BLOCKER_LABELS: Record<string, string> = {
  PROFILE_DELETED: '삭제됨',
  PROFILE_NOT_ACTIVE: '승인 전',
  BUSINESS_INELIGIBLE: '업체가 활성 상태가 아니거나 유형이 다름',
  BUSINESS_CHANGED: '승인 뒤 업체 정보가 바뀜(재검수 필요)',
  CONTRACT_MISSING: '계약 기간 없음',
  CONTRACT_NOT_STARTED: '계약 시작 전',
  CONTRACT_EXPIRED: '계약 끝남',
  PROFILE_UNAVAILABLE: '프로필을 확인할 수 없음',
};

export function partnerBlockerLabel(code: string): string {
  return PARTNER_BLOCKER_LABELS[code] ?? code;
}

export const AUDIT_ACTION_LABELS: Record<string, string> = {
  CREATE: '등록',
  UPDATE: '내용 수정',
  STATUS: '상태 변경',
  REVIEW: '검수',
  DELETE: '삭제',
};

export const DECISION_LABELS: Record<PartnerDecision, string> = {
  APPROVE: '승인',
  NEEDS_CORRECTION: '보완 요청',
  REJECT: '반려',
};

/** 서버 PartnerStatus.canTransitionTo: 어느 상태든 검수 요청 가능, 승인·검수 대기에서만 중지·만료. 승인은 검수로만. */
export function nextStatuses(from: PartnerStatus): PartnerStatus[] {
  const next: PartnerStatus[] = from === 'PENDING_REVIEW' ? [] : ['PENDING_REVIEW'];
  if (from === 'ACTIVE' || from === 'PENDING_REVIEW') next.push('SUSPENDED', 'EXPIRED');
  return next;
}

export function transitionLabel(from: PartnerStatus, to: PartnerStatus): string {
  if (to === 'PENDING_REVIEW') return from === 'DRAFT' ? '검수 요청' : '재검수 요청';
  if (to === 'SUSPENDED') return '중지';
  return '만료 처리';
}

export const PHONE_PATTERN = /^\+?[0-9][0-9 ()-]{5,28}[0-9]$/;

// ---- 폼 ↔ 서버 details ----

export interface PartnerFormValues {
  businessId?: number;
  serviceType?: PartnerServiceType;
  serviceRegionCodes?: string[];
  displayName?: string;
  introduction?: string;
  publicContact?: string;
  workCases?: {
    title?: string;
    description?: string;
    materialReference?: string;
    rightsEvidence?: string;
  }[];
  priceMode?: PriceMode;
  priceMinWon?: number | null;
  priceMaxWon?: number | null;
  priceBasis?: string;
  priceAsOf?: string;
  priceSource?: string;
  contractReference?: string;
  contractVersion?: string;
  contractStartsAt?: string;
  contractEndsAt?: string;
}

function text(value: string | undefined): string | null {
  const trimmed = value?.trim();
  return trimmed ? trimmed : null;
}

function num(value: number | null | undefined): number | null {
  return value === undefined || value === null || Number.isNaN(value) ? null : value;
}

export function toPartnerDetails(values: PartnerFormValues): PartnerDetails {
  const mode = values.priceMode ?? 'UNKNOWN';
  const known = mode !== 'UNKNOWN';
  const contract = {
    reference: text(values.contractReference),
    version: text(values.contractVersion),
    startsAt: seoulInputToInstant(values.contractStartsAt),
    endsAt: seoulInputToInstant(values.contractEndsAt),
  };
  return {
    serviceType: values.serviceType as PartnerServiceType,
    serviceRegionCodes: [...(values.serviceRegionCodes ?? [])].sort(),
    content: {
      displayName: text(values.displayName) ?? '',
      introduction: text(values.introduction) ?? '',
      publicContact: text(values.publicContact) ?? '',
      workCases: (values.workCases ?? []).map((w) => ({
        title: text(w.title) ?? '',
        description: text(w.description) ?? '',
        materialReference: text(w.materialReference) ?? '',
        rightsEvidence: text(w.rightsEvidence) ?? '',
      })),
      // 서버는 "모름"일 때 가격 값이 하나라도 있으면 거절하므로 모드에 맞춰 비웁니다.
      priceGuidance: {
        mode,
        minWon: known ? num(values.priceMinWon) : null,
        maxWon: mode === 'RANGE' ? num(values.priceMaxWon) : null,
        basis: known ? text(values.priceBasis) : null,
        asOf: known ? text(values.priceAsOf) : null,
        source: known ? text(values.priceSource) : null,
      },
      contract: Object.values(contract).every((v) => v === null) ? null : contract,
    },
  };
}

export function toPartnerFormValues(
  businessId: number | undefined,
  d: PartnerDetails,
): PartnerFormValues {
  const c = d.content;
  const p = c.priceGuidance;
  return {
    businessId,
    serviceType: d.serviceType,
    serviceRegionCodes: d.serviceRegionCodes,
    displayName: c.displayName,
    introduction: c.introduction,
    publicContact: c.publicContact,
    workCases: c.workCases.map((w) => ({ ...w })),
    priceMode: p.mode,
    priceMinWon: p.minWon,
    priceMaxWon: p.maxWon,
    priceBasis: p.basis ?? undefined,
    priceAsOf: p.asOf ?? undefined,
    priceSource: p.source ?? undefined,
    contractReference: c.contract?.reference ?? undefined,
    contractVersion: c.contract?.version ?? undefined,
    contractStartsAt: instantToSeoulInput(c.contract?.startsAt ?? null),
    contractEndsAt: instantToSeoulInput(c.contract?.endsAt ?? null),
  };
}

/** 검수 요청·승인 전에 빠진 계약 자료(서버 PartnerValidation.submission 기준) */
export function missingForSubmission(d: PartnerDetails, now: Date = new Date()): string[] {
  const c = d.content.contract;
  const missing: string[] = [];
  if (!c?.reference) missing.push('계약 참조');
  if (!c?.version) missing.push('계약 버전');
  if (!c?.startsAt || !c.endsAt) missing.push('계약 기간');
  else if (new Date(c.endsAt) <= now) missing.push('계약 종료가 지났음');
  return missing;
}

export const PARTNER_ERROR_COPY: Record<string, string> = {
  PARTNER_VERSION_CONFLICT:
    '그사이 제휴 정보나 업체 정보가 바뀌었어요. 아무것도 저장하지 않았어요. 최신 내용을 확인한 뒤 다시 해 주세요.',
  PARTNER_STATUS_INVALID: '지금 상태에서는 그렇게 바꿀 수 없어요. 최신 상태를 확인해 주세요.',
  PARTNER_NOT_FOUND: '제휴 프로필이 없거나 이미 삭제됐어요.',
  PARTNER_REQUEST_CONFLICT: '등록 요청이 겹쳤어요. 다시 저장해 주세요.',
  PARTNER_ALREADY_EXISTS:
    '이 업체에는 이미 제휴 프로필이 있어요(삭제한 프로필 포함). 목록에 있으면 그 프로필을 수정해 주세요.',
  PARTNER_DELETED: '이미 삭제된 제휴라 다시 등록하지 않았어요.',
  PARTNER_BUSINESS_INELIGIBLE:
    '업체가 활성 상태가 아니거나 유형(이사·인테리어)이 맞지 않아요. 사업자 관리에서 확인해 주세요.',
  COMMON_INVALID_REQUEST: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
  INVALID_INPUT_VALUE: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
};
