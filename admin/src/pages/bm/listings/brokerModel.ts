import type { BrokerDecision, BrokerDetails, BrokerStatus } from '@/api/brokerOffices';
import { instantToSeoulInput, seoulInputToInstant } from '@/pages/bm/ads/campaignModel';

export const BROKER_STATUS_LABELS: Record<BrokerStatus, string> = {
  DRAFT: '작성 중',
  PENDING_REVIEW: '확인 대기',
  VERIFIED: '확인됨',
  NEEDS_CORRECTION: '보완 필요',
  REJECTED: '반려',
  SUSPENDED: '중지',
  EXPIRED: '만료',
};

export const BROKER_STATUS_COLORS: Record<BrokerStatus, string> = {
  DRAFT: 'default',
  PENDING_REVIEW: 'processing',
  VERIFIED: 'success',
  NEEDS_CORRECTION: 'warning',
  REJECTED: 'error',
  SUSPENDED: 'warning',
  EXPIRED: 'default',
};

export const BROKER_BLOCKER_LABELS: Record<string, string> = {
  OFFICE_DELETED: '삭제됨',
  OFFICE_NOT_VERIFIED: '확인 전',
  OFFICE_UNAVAILABLE: '사무소를 확인할 수 없음',
  BUSINESS_INELIGIBLE: '업체가 활성 상태가 아니거나 공인중개사 유형이 아님',
  BUSINESS_CHANGED: '확인 뒤 업체 정보가 바뀜(재확인 필요)',
  VERIFICATION_EXPIRED: '확인 유효 기간 끝남',
};

export function brokerBlockerLabel(code: string): string {
  return BROKER_BLOCKER_LABELS[code] ?? code;
}

export const BROKER_DECISION_LABELS: Record<BrokerDecision, string> = {
  CONFIRM: '확인',
  NEEDS_CORRECTION: '보완 요청',
  REJECT: '반려',
};

export const AUDIT_ACTION_LABELS: Record<string, string> = {
  CREATE: '등록',
  UPDATE: '정보 수정',
  STATUS: '상태 변경',
  REVIEW: '확인 심사',
  DELETE: '삭제',
};

/** 서버 BrokerStatus.canTransitionTo: 확인 대기 외 어디서든 확인 요청, 확인됨·확인 대기에서만 중지·만료 */
export function nextBrokerStatuses(from: BrokerStatus): BrokerStatus[] {
  const next: BrokerStatus[] = from === 'PENDING_REVIEW' ? [] : ['PENDING_REVIEW'];
  if (from === 'VERIFIED' || from === 'PENDING_REVIEW') next.push('SUSPENDED', 'EXPIRED');
  return next;
}

export function brokerTransitionLabel(from: BrokerStatus, to: BrokerStatus): string {
  if (to === 'PENDING_REVIEW') return from === 'DRAFT' ? '확인 요청' : '재확인 요청';
  if (to === 'SUSPENDED') return '중지';
  return '만료 처리';
}

export const PHONE_PATTERN = /^\+?[0-9][0-9 ()-]{5,28}[0-9]$/;

export interface BrokerFormValues {
  businessId?: number;
  officeName?: string;
  address?: string;
  registrationNumber?: string;
  representativeName?: string;
  contactName?: string;
  contactPhone?: string;
  serviceRegionCodes?: string[];
}

const trim = (value: string | undefined) => value?.trim() ?? '';

export function toBrokerDetails(values: BrokerFormValues): BrokerDetails {
  return {
    officeName: trim(values.officeName),
    address: trim(values.address),
    registrationNumber: trim(values.registrationNumber),
    representativeName: trim(values.representativeName),
    contactName: trim(values.contactName),
    contactPhone: trim(values.contactPhone),
    serviceRegionCodes: [...(values.serviceRegionCodes ?? [])].sort(),
  };
}

export function toBrokerFormValues(businessId: number, d: BrokerDetails): BrokerFormValues {
  return { businessId, ...d };
}

/**
 * 확인 심사 입력 검사(서버 BrokerValidation.review 기준). 문제가 없으면 빈 목록.
 * 시각은 화면의 서울 시각 입력값(YYYY-MM-DDTHH:mm)입니다.
 */
export function brokerReviewProblems(
  input: { checkedAt?: string; validUntil?: string },
  now: Date = new Date(),
): string[] {
  const problems: string[] = [];
  const checked = seoulInputToInstant(input.checkedAt);
  const until = seoulInputToInstant(input.validUntil);
  if (!checked) problems.push('확인한 시각을 넣어 주세요.');
  else if (new Date(checked) > now) problems.push('확인한 시각은 지금보다 뒤일 수 없어요.');
  if (until) {
    if (new Date(until) <= now) problems.push('유효 기한은 지금보다 뒤여야 해요.');
    else if (checked && new Date(until) <= new Date(checked))
      problems.push('유효 기한은 확인한 시각보다 뒤여야 해요.');
  }
  return problems;
}

export function nowSeoulInput(now: Date = new Date()): string {
  return instantToSeoulInput(now.toISOString())!;
}

export const BROKER_ERROR_COPY: Record<string, string> = {
  BROKER_VERSION_CONFLICT:
    '그사이 사무소나 업체 정보가 바뀌었어요. 아무것도 저장하지 않았어요. 최신 내용을 확인한 뒤 다시 해 주세요.',
  BROKER_STATUS_INVALID: '지금 상태에서는 그렇게 바꿀 수 없어요. 최신 상태를 확인해 주세요.',
  BROKER_NOT_FOUND: '중개사무소가 없거나 이미 삭제됐어요.',
  BROKER_REQUEST_CONFLICT: '등록 요청이 겹쳤어요. 다시 저장해 주세요.',
  BROKER_ALREADY_EXISTS:
    '이 업체에는 이미 사무소가 있어요(삭제한 사무소 포함). 목록에 있으면 그 사무소를 수정해 주세요.',
  BROKER_DELETED: '이미 삭제된 사무소라 다시 등록하지 않았어요.',
  BROKER_BUSINESS_INELIGIBLE:
    '업체가 활성 상태가 아니거나 공인중개사 유형이 아니에요. 사업자 관리에서 확인해 주세요.',
  COMMON_INVALID_REQUEST: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
  INVALID_INPUT_VALUE: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
};
