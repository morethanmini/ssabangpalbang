import type {
  Listing,
  ListingContent,
  ListingDecision,
  ListingDetails,
  ListingEffectiveState,
  ListingLifecycleAction,
  ListingLifecycleState,
  ListingStatus,
  TradeType,
} from '@/api/listings';

export const TRADE_TYPE_LABELS: Record<TradeType, string> = {
  SALE: '매매',
  JEONSE: '전세',
  MONTHLY_RENT: '월세',
};

export const LISTING_STATUS_LABELS: Record<ListingStatus, string> = {
  DRAFT: '작성 중',
  PENDING_REVIEW: '검수 대기',
  ACTIVE: '승인',
  NEEDS_CORRECTION: '보완 필요',
  REJECTED: '반려',
  SUSPENDED: '중지',
};

export const LISTING_STATUS_COLORS: Record<ListingStatus, string> = {
  DRAFT: 'default',
  PENDING_REVIEW: 'processing',
  ACTIVE: 'success',
  NEEDS_CORRECTION: 'warning',
  REJECTED: 'error',
  SUSPENDED: 'warning',
};

export const LISTING_DECISION_LABELS: Record<ListingDecision, string> = {
  APPROVE: '승인',
  NEEDS_CORRECTION: '보완 요청',
  REJECT: '반려',
};

export const LISTING_BLOCKER_LABELS: Record<string, string> = {
  LISTING_DELETED: '삭제됨',
  LISTING_NOT_APPROVED: '승인 전',
  LISTING_UNAVAILABLE: '매물을 확인할 수 없음',
  APPROVAL_MISSING: '승인 기록 없음',
  BUSINESS_INELIGIBLE: '업체가 활성 상태가 아님',
  BUSINESS_CHANGED: '승인 뒤 업체 정보가 바뀜',
  OFFICE_DELETED: '사무소가 삭제됨',
  OFFICE_NOT_VERIFIED: '사무소 확인 전',
  OFFICE_CHANGED: '승인 뒤 사무소 정보가 바뀜',
  OFFICE_REGION_MISMATCH: '단지가 사무소 영업 지역 밖',
  VERIFICATION_EXPIRED: '사무소 확인 기한 끝남',
  APARTMENT_INELIGIBLE: '서울 등록 단지가 아님',
  APARTMENT_CHANGED: '승인 뒤 단지 정보가 바뀜',
  DETAILS_CHANGED: '승인 뒤 매물 상세가 바뀜',
  LISTING_COMPLETED: '거래 완료',
  LISTING_EXPIRED: '매물 기한 끝남',
  LISTING_CONFIRMATION_REQUIRED: '재확인 필요',
};

export const EFFECTIVE_STATE_LABELS: Record<ListingEffectiveState, string> = {
  ...LISTING_STATUS_LABELS,
  DELETED: '삭제됨',
  COMPLETED: '거래 완료',
  EXPIRED: '만료',
  NEEDS_CONFIRMATION: '재확인 필요',
};

export const EFFECTIVE_STATE_COLORS: Record<ListingEffectiveState, string> = {
  ...LISTING_STATUS_COLORS,
  DELETED: 'default',
  COMPLETED: 'default',
  EXPIRED: 'error',
  NEEDS_CONFIRMATION: 'warning',
};

export const LIFECYCLE_STATE_LABELS: Record<ListingLifecycleState, string> = {
  AVAILABLE: '거래 가능',
  NEEDS_CONFIRMATION: '재확인 필요',
  COMPLETED: '거래 완료',
  EXPIRED: '만료',
};

export const LIFECYCLE_ACTION_LABELS: Record<ListingLifecycleAction, string> = {
  SET_DEADLINES: '기한 설정',
  REQUEST_CONFIRMATION: '재확인 요청',
  RECONFIRM: '재확인 완료',
  COMPLETE: '거래 완료',
  EXPIRE: '만료',
  SUSPEND: '중지',
  RESTORE: '복구',
};

/**
 * 서버 PropertyListingService.lifecycle 기준으로 지금 누를 수 있는 운영 명령.
 * 중지(SUSPEND)는 기존 상태 변경 버튼과 같아서 뺍니다.
 */
export function availableLifecycleActions(
  listing: Pick<Listing, 'status' | 'lifecycle' | 'deletedAt'>,
): ListingLifecycleAction[] {
  const state = listing.lifecycle.state;
  if (listing.deletedAt || state === 'COMPLETED' || state === 'EXPIRED') return ['RESTORE'];
  const actions: ListingLifecycleAction[] = [];
  if (state === 'AVAILABLE' && listing.status !== 'SUSPENDED') actions.push('SET_DEADLINES');
  if (state !== 'NEEDS_CONFIRMATION') actions.push('REQUEST_CONFIRMATION');
  actions.push('RECONFIRM', 'COMPLETE', 'EXPIRE');
  if (listing.status === 'SUSPENDED') actions.push('RESTORE');
  return actions;
}

/** 서버 ListingValidation.lifecycle 의 증빙 참조 형식 */
export const EVIDENCE_REFERENCE_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:-]{0,99}$/;

export function lifecycleNeedsEvidence(action: ListingLifecycleAction): boolean {
  return action === 'COMPLETE' || action === 'RECONFIRM' || action === 'RESTORE';
}

export function listingBlockerLabel(code: string): string {
  return LISTING_BLOCKER_LABELS[code] ?? code;
}

export const LISTING_AUDIT_LABELS: Record<string, string> = {
  CREATE: '등록',
  UPDATE: '상세 수정',
  STATUS: '상태 변경',
  REVIEW: '검수',
  DELETE: '삭제',
};

/** 서버 ListingStatus.canTransitionTo: 어디서든 검수 요청, 검수 대기·승인에서만 중지. 승인은 검수로만. */
export function nextListingStatuses(from: ListingStatus): ListingStatus[] {
  const next: ListingStatus[] = from === 'PENDING_REVIEW' ? [] : ['PENDING_REVIEW'];
  if (from === 'PENDING_REVIEW' || from === 'ACTIVE') next.push('SUSPENDED');
  return next;
}

export function listingTransitionLabel(from: ListingStatus, to: ListingStatus): string {
  if (to === 'PENDING_REVIEW') return from === 'DRAFT' ? '검수 요청' : '재검수 요청';
  return '중지';
}

/** 호가 한 줄 표시. 억·만 단위로 읽기 쉽게 */
export function formatWonKorean(won: number): string {
  const eok = Math.floor(won / 100_000_000);
  const man = Math.floor((won % 100_000_000) / 10_000);
  const rest = won % 10_000;
  const parts = [eok ? `${eok}억` : '', man ? `${man.toLocaleString('ko-KR')}만` : ''].filter(
    Boolean,
  );
  if (rest || parts.length === 0) return `${won.toLocaleString('ko-KR')}원`;
  return `${parts.join(' ')}원`;
}

export function priceText(content: ListingContent): string {
  const p = content.price;
  if (!p || !content.tradeType) return '—';
  if (content.tradeType === 'SALE' && p.saleWon !== null)
    return `매매 ${formatWonKorean(p.saleWon)}`;
  if (content.tradeType === 'JEONSE' && p.depositWon !== null)
    return `전세 ${formatWonKorean(p.depositWon)}`;
  if (p.depositWon !== null && p.monthlyRentWon !== null)
    return `월세 ${formatWonKorean(p.depositWon)} / ${formatWonKorean(p.monthlyRentWon)}`;
  return '—';
}

export const PHONE_PATTERN = /^\+?[0-9][0-9 ()-]{5,28}[0-9]$/;

export interface ListingFormValues {
  officeId?: number;
  sourceReference?: string;
  apartmentId?: number | null;
  title?: string;
  tradeType?: TradeType;
  exclusiveArea?: number | null;
  floorDescription?: string;
  saleWon?: number | null;
  depositWon?: number | null;
  monthlyRentWon?: number | null;
  moveInDescription?: string;
  confirmedOn?: string;
  publicContact?: string;
  photos?: { materialReference?: string; rightsEvidence?: string }[];
  sourceEvidence?: string;
  advertisingInformation?: string;
}

function text(value: string | undefined): string | null {
  const trimmed = value?.trim();
  return trimmed ? trimmed : null;
}

function num(value: number | null | undefined): number | null {
  return value === undefined || value === null || Number.isNaN(value) ? null : value;
}

/** 거래 유형에 맞는 가격 칸만 보냅니다(서버는 다른 유형의 금액이 남아 있으면 거절). 다 비면 null. */
function toPrice(values: ListingFormValues): ListingContent['price'] {
  const sale = num(values.saleWon);
  const deposit = num(values.depositWon);
  const monthly = num(values.monthlyRentWon);
  switch (values.tradeType) {
    case 'SALE':
      return sale === null ? null : { saleWon: sale, depositWon: null, monthlyRentWon: null };
    case 'JEONSE':
      return deposit === null ? null : { saleWon: null, depositWon: deposit, monthlyRentWon: null };
    case 'MONTHLY_RENT':
      return deposit === null && monthly === null
        ? null
        : { saleWon: null, depositWon: deposit, monthlyRentWon: monthly };
    default:
      return null;
  }
}

export function toListingDetails(values: ListingFormValues): ListingDetails {
  return {
    apartmentId: values.apartmentId as number,
    content: {
      title: text(values.title) ?? '',
      tradeType: values.tradeType ?? null,
      exclusiveArea: num(values.exclusiveArea),
      floorDescription: text(values.floorDescription),
      price: toPrice(values),
      moveInDescription: text(values.moveInDescription),
      confirmedOn: text(values.confirmedOn),
      publicContact: text(values.publicContact),
      photos: (values.photos ?? []).map((photo) => ({
        materialReference: text(photo.materialReference) ?? '',
        rightsEvidence: text(photo.rightsEvidence) ?? '',
      })),
      sourceEvidence: text(values.sourceEvidence),
      advertisingInformation: text(values.advertisingInformation),
    },
  };
}

export function toListingFormValues(
  officeId: number,
  sourceReference: string,
  d: ListingDetails,
): ListingFormValues {
  const c = d.content;
  return {
    officeId,
    sourceReference,
    apartmentId: d.apartmentId,
    title: c.title,
    tradeType: c.tradeType ?? undefined,
    exclusiveArea: c.exclusiveArea,
    floorDescription: c.floorDescription ?? undefined,
    saleWon: c.price?.saleWon ?? null,
    depositWon: c.price?.depositWon ?? null,
    monthlyRentWon: c.price?.monthlyRentWon ?? null,
    moveInDescription: c.moveInDescription ?? undefined,
    confirmedOn: c.confirmedOn ?? undefined,
    publicContact: c.publicContact ?? undefined,
    photos: c.photos.map((photo) => ({ ...photo })),
    sourceEvidence: c.sourceEvidence ?? undefined,
    advertisingInformation: c.advertisingInformation ?? undefined,
  };
}

/** 검수 요청·승인 전에 빠진 자료(서버 ListingValidation.details(complete=true) 기준) */
export function missingForSubmission(c: ListingContent): string[] {
  const missing: string[] = [];
  const need = (ok: unknown, label: string) => {
    if (ok === null || ok === undefined || ok === false) missing.push(label);
  };
  need(c.tradeType, '거래 유형');
  need(c.exclusiveArea, '전용면적');
  need(c.floorDescription, '층');
  need(c.price, '가격');
  need(c.moveInDescription, '입주 가능 시기');
  need(c.confirmedOn, '확인일');
  need(c.publicContact, '공개 연락처');
  need(c.photos.length > 0, '사진 근거(1개 이상)');
  need(c.sourceEvidence, '원본 근거');
  need(c.advertisingInformation, '광고 표시 정보');
  return missing;
}

export const LISTING_ERROR_COPY: Record<string, string> = {
  LISTING_VERSION_CONFLICT:
    '그사이 매물·사무소·업체·단지 정보가 바뀌었어요. 아무것도 저장하지 않았어요. 최신 내용을 확인한 뒤 다시 해 주세요.',
  LISTING_STATUS_INVALID: '지금 상태에서는 그렇게 바꿀 수 없어요. 최신 상태를 확인해 주세요.',
  LISTING_NOT_FOUND: '매물이 없거나 이미 삭제됐어요.',
  LISTING_REQUEST_CONFLICT: '등록 요청이 겹쳤어요. 다시 저장해 주세요.',
  LISTING_DUPLICATE_REFERENCE:
    '이 사무소에 같은 원본 매물번호가 이미 있어요(삭제한 매물 포함). 번호를 확인해 주세요.',
  LISTING_DELETED: '이미 삭제된 매물이라 다시 등록하지 않았어요.',
  LISTING_OFFICE_INELIGIBLE:
    '이 작업을 할 수 있는 사무소가 아니에요. 사무소가 확인됨 상태이고 업체가 활성인지 확인해 주세요.',
  LISTING_APARTMENT_INELIGIBLE: '서울에 등록된 단지만 연결할 수 있어요. 단지를 다시 골라 주세요.',
  COMMON_INVALID_REQUEST: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
  INVALID_INPUT_VALUE: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
};
