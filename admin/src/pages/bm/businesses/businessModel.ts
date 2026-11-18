import type { BusinessDetails, BusinessStatus, BusinessType } from '@/api/businesses';

export const BUSINESS_TYPE_LABELS: Record<BusinessType, string> = {
  DEVELOPER_ADVERTISER: '분양 광고주',
  MOVING_PARTNER: '이사',
  INTERIOR_PARTNER: '인테리어',
  REAL_ESTATE_BROKER: '공인중개사',
};

export const BUSINESS_STATUS_LABELS: Record<BusinessStatus, string> = {
  DRAFT: '작성 중',
  PENDING_REVIEW: '검토 중',
  ACTIVE: '활성',
  SUSPENDED: '중지',
  EXPIRED: '만료',
};

export const BUSINESS_STATUS_COLORS: Record<BusinessStatus, string> = {
  DRAFT: 'default',
  PENDING_REVIEW: 'processing',
  ACTIVE: 'success',
  SUSPENDED: 'warning',
  EXPIRED: 'default',
};

/** 서버 BusinessStatus.canTransitionTo 와 같은 표. 중지·만료 뒤 활성은 재검토를 거칩니다. */
export const BUSINESS_AUDIT_ACTION_LABELS: Record<string, string> = {
  CREATE_BUSINESS: '등록',
  UPDATE_BUSINESS: '정보 수정',
  CHANGE_BUSINESS_STATUS: '상태 변경',
  DELETE_BUSINESS: '삭제',
};

export const NEXT_STATUSES: Record<BusinessStatus, BusinessStatus[]> = {
  DRAFT: ['PENDING_REVIEW'],
  PENDING_REVIEW: ['ACTIVE', 'DRAFT'],
  ACTIVE: ['SUSPENDED', 'EXPIRED'],
  SUSPENDED: ['PENDING_REVIEW'],
  EXPIRED: ['PENDING_REVIEW'],
};

/** 상태 변경 버튼 이름. 같은 목표 상태라도 출발 상태에 따라 뜻이 달라 따로 둡니다. */
export function transitionLabel(from: BusinessStatus, to: BusinessStatus): string {
  if (to === 'PENDING_REVIEW') return from === 'DRAFT' ? '검토 요청' : '재검토 요청';
  if (to === 'DRAFT') return '보완 요청(작성 중으로)';
  if (to === 'ACTIVE') return '활성화';
  if (to === 'SUSPENDED') return '중지';
  return '만료 처리';
}

export const PHONE_PATTERN = /^\+?[0-9][0-9 ()-]{5,28}[0-9]$/;

export interface BusinessFormValues {
  businessType?: BusinessType;
  businessName?: string;
  businessRegistrationNumber?: string;
  contactName?: string;
  contactPhone?: string;
  contactEmail?: string;
}

function trimOrNull(value: string | undefined): string | null {
  const trimmed = value?.trim();
  return trimmed ? trimmed : null;
}

/** 사업자번호는 123-45-67890 처럼 넣어도 숫자 10자리로 보냅니다. */
export function normalizeRegistrationNumber(value: string | undefined): string | null {
  const digits = value?.replace(/[\s-]/g, '');
  return digits ? digits : null;
}

/** 폼 검증을 통과한 값 → 서버 details(빈 선택값은 null) */
export function toBusinessDetails(values: BusinessFormValues): BusinessDetails {
  return {
    businessType: values.businessType as BusinessType,
    businessName: values.businessName?.trim() ?? '',
    businessRegistrationNumber: normalizeRegistrationNumber(values.businessRegistrationNumber),
    contactName: values.contactName?.trim() ?? '',
    contactPhone: values.contactPhone?.trim() ?? '',
    contactEmail: trimOrNull(values.contactEmail),
  };
}

export function toFormValues(details: BusinessDetails): BusinessFormValues {
  return {
    businessType: details.businessType,
    businessName: details.businessName,
    businessRegistrationNumber: details.businessRegistrationNumber ?? undefined,
    contactName: details.contactName,
    contactPhone: details.contactPhone,
    contactEmail: details.contactEmail ?? undefined,
  };
}

export interface CreateAttempt {
  requestId: string;
  body: string;
}

/**
 * 등록 재시도 키. 응답을 못 받은 같은 내용의 재시도는 같은 키를 써서 중복 등록을 막고,
 * 내용을 고쳤으면 새 키를 씁니다(같은 키에 다른 내용은 서버가 409). 광고 등록도 같이 씁니다.
 */
export function nextCreateAttempt(
  previous: CreateAttempt | null,
  payload: unknown,
  newId: () => string,
): CreateAttempt {
  const body = JSON.stringify(payload);
  if (previous && previous.body === body) return previous;
  return { requestId: newId(), body };
}

export const BUSINESS_ERROR_COPY: Record<string, string> = {
  BUSINESS_VERSION_CONFLICT:
    '다른 관리자가 먼저 바꿨어요. 아무것도 저장하지 않았어요. 최신 내용을 확인한 뒤 다시 해 주세요.',
  BUSINESS_STATUS_TRANSITION_INVALID:
    '지금 상태에서는 그렇게 바꿀 수 없어요. 최신 상태를 확인해 주세요.',
  BUSINESS_NOT_FOUND: '업체가 없거나 이미 삭제됐어요.',
  BUSINESS_REQUEST_CONFLICT: '등록 요청이 겹쳤어요. 다시 저장해 주세요.',
  BUSINESS_DELETED: '이미 삭제된 업체라 다시 등록하지 않았어요.',
};
