import type {
  CampaignDetails,
  CampaignPlacement,
  CampaignStatus,
  CampaignType,
} from '@/api/campaigns';
import { SEOUL_DISTRICTS } from '@/constants/seoulDistricts';

export const CAMPAIGN_TYPE_LABELS: Record<CampaignType, string> = {
  PRESALE: '분양',
  UNSOLD: '미분양',
};

export const PLACEMENT_LABELS: Record<CampaignPlacement, string> = {
  MAP: '지도',
  LIST: '목록',
  DETAIL: '상세',
};

export const CAMPAIGN_STATUS_LABELS: Record<CampaignStatus, string> = {
  DRAFT: '작성 중',
  PENDING_REVIEW: '검수 대기',
  APPROVED: '승인',
  SUSPENDED: '중지',
  EXPIRED: '만료',
};

export const CAMPAIGN_STATUS_COLORS: Record<CampaignStatus, string> = {
  DRAFT: 'default',
  PENDING_REVIEW: 'processing',
  APPROVED: 'success',
  SUSPENDED: 'warning',
  EXPIRED: 'default',
};

/** eligibility.phase. 승인 상태여도 기간·근거·업체 상태에 따라 실제 노출 준비 여부가 다릅니다. */
export const PHASE_LABELS: Record<string, string> = {
  DRAFT: '작성 중',
  PENDING_REVIEW: '검수 대기',
  READY: '노출 준비 완료',
  SCHEDULED: '시작 전',
  BLOCKED: '노출 막힘',
  SUSPENDED: '중지',
  EXPIRED: '만료',
  DELETED: '삭제됨',
};

export const BLOCKER_LABELS: Record<string, string> = {
  DELETED: '삭제됨',
  NOT_APPROVED: '승인 전',
  UNREVIEWED_REVISION: '현재 소재가 아직 검수 전',
  BUSINESS_INELIGIBLE: '광고주 업체가 활성 상태가 아님',
  PERIOD_ENDED: '광고 기간 끝남',
  INCOMPLETE_OR_INVALID_EVIDENCE: '필수 자료가 빠졌거나 맞지 않음',
  NOT_STARTED: '광고 시작 전',
  EXTERNAL_DISPLAY_DISABLED: '앱 광고 노출 기능이 아직 꺼져 있음',
};

export function blockerLabel(code: string): string {
  return BLOCKER_LABELS[code] ?? code;
}

/** 서버 CampaignStatus.canTransitionTo 와 같은 표. 승인은 상태 변경이 아니라 검수로만 합니다. */
export const CAMPAIGN_AUDIT_ACTION_LABELS: Record<string, string> = {
  CREATE_CAMPAIGN: '등록',
  UPDATE_CAMPAIGN: '소재 수정',
  CHANGE_STATUS: '상태 변경',
  REVIEW_CAMPAIGN: '검수',
  DELETE_CAMPAIGN: '삭제',
};

export const CAMPAIGN_DECISION_LABELS: Record<'APPROVE' | 'REQUEST_CHANGES', string> = {
  APPROVE: '승인',
  REQUEST_CHANGES: '보완 요청',
};

export const NEXT_STATUSES: Record<CampaignStatus, CampaignStatus[]> = {
  DRAFT: ['PENDING_REVIEW'],
  PENDING_REVIEW: ['DRAFT'],
  APPROVED: ['SUSPENDED', 'EXPIRED'],
  SUSPENDED: ['PENDING_REVIEW'],
  EXPIRED: ['PENDING_REVIEW'],
};

export function transitionLabel(from: CampaignStatus, to: CampaignStatus): string {
  if (to === 'PENDING_REVIEW') return from === 'DRAFT' ? '검수 요청' : '재검수 요청';
  if (to === 'DRAFT') return '작성 중으로 되돌리기';
  if (to === 'SUSPENDED') return '중지';
  return '만료 처리';
}

export const REGION_OPTIONS = [
  { value: '11', label: '서울 전체' },
  ...SEOUL_DISTRICTS.map((district) => ({ value: district.code, label: district.name })),
];

export const PHONE_PATTERN = /^\+?[0-9][0-9 ()-]{5,28}[0-9]$/;

const BLOCKED_HOST_SUFFIXES = ['.localhost', '.local', '.internal', '.localdomain', '.home.arpa'];
const HOST_PATTERN =
  /^(?=.{1,253}$)[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*\.[a-z]{2,63}$/;

/** 서버 validateUrl 과 같은 기준: HTTPS, 도메인 이름, 기본 포트, 로그인 정보 없음 */
export function isAllowedLandingUrl(value: string): boolean {
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    return false;
  }
  const host = url.hostname.toLowerCase();
  return (
    url.protocol === 'https:' &&
    !url.username &&
    !url.password &&
    (url.port === '' || url.port === '443') &&
    HOST_PATTERN.test(host) &&
    !BLOCKED_HOST_SUFFIXES.some((suffix) => host.endsWith(suffix))
  );
}

// ---- 시각 변환 (화면은 서울 시각 "YYYY-MM-DDTHH:mm", 서버는 Instant) ----

const SEOUL_PARTS = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

export function instantToSeoulInput(value: string | null): string | undefined {
  if (!value) return undefined;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return undefined;
  const p = Object.fromEntries(SEOUL_PARTS.formatToParts(date).map((x) => [x.type, x.value]));
  return `${p.year}-${p.month}-${p.day}T${p.hour}:${p.minute}`;
}

export function seoulInputToInstant(value: string | undefined): string | null {
  if (!value) return null;
  const date = new Date(`${value}:00+09:00`);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

// ---- 폼 ↔ 서버 details ----

export interface CampaignFormValues {
  businessId?: number;
  type?: CampaignType;
  siteName?: string;
  address?: string;
  latitude?: number | null;
  longitude?: number | null;
  regionCode?: string;
  placements?: CampaignPlacement[];
  title?: string;
  description?: string;
  landingUrl?: string;
  publicContact?: string;
  supply?: {
    totalUnits?: number | null;
    availableUnits?: number | null;
    asOf?: string;
    source?: string;
  };
  price?: {
    minWon?: number | null;
    maxWon?: number | null;
    basis?: string;
    asOf?: string;
    source?: string;
  };
  material?: { reference?: string; rightsEvidence?: string };
  contract?: { reference?: string; version?: string; startsAt?: string; endsAt?: string };
  startsAt?: string;
  endsAt?: string;
  budgetWon?: number | null;
}

function text(value: string | undefined): string | null {
  const trimmed = value?.trim();
  return trimmed ? trimmed : null;
}

function num(value: number | null | undefined): number | null {
  return value === undefined || value === null || Number.isNaN(value) ? null : value;
}

/** 묶음 안이 모두 비었으면 묶음 자체를 null 로(서버 초안 허용 형태) */
function group<T extends Record<string, unknown>>(value: T): T | null {
  return Object.values(value).every((v) => v === null) ? null : value;
}

export function toCampaignDetails(values: CampaignFormValues): CampaignDetails {
  return {
    type: values.type ?? null,
    siteName: text(values.siteName),
    address: text(values.address),
    latitude: num(values.latitude),
    longitude: num(values.longitude),
    regionCode: values.regionCode ?? null,
    placements: values.placements ?? [],
    title: text(values.title),
    description: text(values.description),
    landingUrl: text(values.landingUrl),
    publicContact: text(values.publicContact),
    supply: group({
      totalUnits: num(values.supply?.totalUnits),
      availableUnits: num(values.supply?.availableUnits),
      asOf: text(values.supply?.asOf),
      source: text(values.supply?.source),
    }),
    price: group({
      minWon: num(values.price?.minWon),
      maxWon: num(values.price?.maxWon),
      basis: text(values.price?.basis),
      asOf: text(values.price?.asOf),
      source: text(values.price?.source),
    }),
    material: group({
      reference: text(values.material?.reference),
      rightsEvidence: text(values.material?.rightsEvidence),
    }),
    contract: group({
      reference: text(values.contract?.reference),
      version: text(values.contract?.version),
      startsAt: seoulInputToInstant(values.contract?.startsAt),
      endsAt: seoulInputToInstant(values.contract?.endsAt),
    }),
    startsAt: seoulInputToInstant(values.startsAt),
    endsAt: seoulInputToInstant(values.endsAt),
    budgetWon: num(values.budgetWon),
  };
}

export function toCampaignFormValues(
  businessId: number | undefined,
  d: CampaignDetails,
): CampaignFormValues {
  const s = (value: string | null) => value ?? undefined;
  return {
    businessId,
    type: d.type ?? undefined,
    siteName: s(d.siteName),
    address: s(d.address),
    latitude: d.latitude,
    longitude: d.longitude,
    regionCode: s(d.regionCode),
    placements: d.placements,
    title: s(d.title),
    description: s(d.description),
    landingUrl: s(d.landingUrl),
    publicContact: s(d.publicContact),
    supply: {
      totalUnits: d.supply?.totalUnits ?? null,
      availableUnits: d.supply?.availableUnits ?? null,
      asOf: s(d.supply?.asOf ?? null),
      source: s(d.supply?.source ?? null),
    },
    price: {
      minWon: d.price?.minWon ?? null,
      maxWon: d.price?.maxWon ?? null,
      basis: s(d.price?.basis ?? null),
      asOf: s(d.price?.asOf ?? null),
      source: s(d.price?.source ?? null),
    },
    material: {
      reference: s(d.material?.reference ?? null),
      rightsEvidence: s(d.material?.rightsEvidence ?? null),
    },
    contract: {
      reference: s(d.contract?.reference ?? null),
      version: s(d.contract?.version ?? null),
      startsAt: instantToSeoulInput(d.contract?.startsAt ?? null),
      endsAt: instantToSeoulInput(d.contract?.endsAt ?? null),
    },
    startsAt: instantToSeoulInput(d.startsAt),
    endsAt: instantToSeoulInput(d.endsAt),
    budgetWon: d.budgetWon,
  };
}

function seoulToday(now: Date): string {
  return instantToSeoulInput(now.toISOString())!.slice(0, 10);
}

/**
 * 검수 요청 전에 빠진 자료를 사람이 읽는 말로 알려 줍니다(서버 validateSubmission 과 같은 기준).
 * 서버가 400 하나로만 거절하므로 화면에서 먼저 무엇이 빠졌는지 보여 줍니다.
 */
export function missingForSubmission(d: CampaignDetails, now: Date = new Date()): string[] {
  const missing: string[] = [];
  const need = (ok: unknown, label: string) => {
    if (ok === null || ok === undefined || ok === false) missing.push(label);
  };
  need(d.type, '광고 유형');
  need(d.siteName, '현장명');
  need(d.address, '주소');
  need(d.latitude !== null && d.longitude !== null, '좌표(위도·경도)');
  need(d.regionCode, '지역');
  need(d.placements.length > 0, '노출 위치');
  need(d.title, '광고 제목');
  need(d.description, '광고 설명');
  need(d.landingUrl, '공식 링크');
  need(d.publicContact, '공개 상담처');
  need(d.startsAt && d.endsAt, '광고 기간');
  if (d.endsAt && new Date(d.endsAt) <= now) missing.push('광고 종료가 지났음');
  need(d.supply?.totalUnits, '전체 세대 수');
  if (d.type === 'UNSOLD' && !d.supply?.availableUnits) missing.push('미분양은 잔여 세대 1 이상');
  need(d.supply?.asOf, '공급 기준일');
  need(d.supply?.source, '공급 출처');
  need(d.price?.minWon !== null && d.price?.minWon !== undefined, '최저 가격');
  need(d.price?.maxWon !== null && d.price?.maxWon !== undefined, '최고 가격');
  need(d.price?.basis, '가격 기준');
  need(d.price?.asOf, '가격 기준일');
  need(d.price?.source, '가격 출처');
  need(d.material?.reference, '소재 참조');
  need(d.material?.rightsEvidence, '소재 사용권 근거');
  need(d.contract?.reference, '계약 참조');
  need(d.contract?.version, '계약 버전');
  need(d.contract?.startsAt && d.contract?.endsAt, '계약 기간');
  const today = seoulToday(now);
  if (d.supply?.asOf && d.supply.asOf > today) missing.push('공급 기준일이 오늘 이후');
  if (d.price?.asOf && d.price.asOf > today) missing.push('가격 기준일이 오늘 이후');
  const c = d.contract;
  if (d.startsAt && d.endsAt && c?.startsAt && c.endsAt) {
    if (new Date(d.startsAt) < new Date(c.startsAt) || new Date(d.endsAt) > new Date(c.endsAt))
      missing.push('광고 기간이 계약 기간 밖');
  }
  return missing;
}

export const CAMPAIGN_ERROR_COPY: Record<string, string> = {
  CAMPAIGN_VERSION_CONFLICT:
    '다른 관리자가 먼저 바꿨어요. 아무것도 저장하지 않았어요. 최신 내용을 확인한 뒤 다시 해 주세요.',
  CAMPAIGN_REVISION_CONFLICT:
    '소재가 그사이 바뀌었어요. 아무것도 저장하지 않았어요. 최신 소재를 확인한 뒤 다시 검수해 주세요.',
  CAMPAIGN_STATUS_INVALID: '지금 상태에서는 그렇게 바꿀 수 없어요. 최신 상태를 확인해 주세요.',
  CAMPAIGN_NOT_FOUND: '광고가 없거나 이미 삭제됐어요.',
  CAMPAIGN_REQUEST_CONFLICT: '등록 요청이 겹쳤어요. 다시 저장해 주세요.',
  CAMPAIGN_DELETED: '이미 삭제된 광고라 다시 등록하지 않았어요.',
  CAMPAIGN_BUSINESS_INELIGIBLE:
    '광고주 업체가 활성 상태가 아니에요. 사업자 관리에서 업체를 먼저 활성화해 주세요.',
  COMMON_INVALID_REQUEST: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
  INVALID_INPUT_VALUE: '입력값이 맞지 않거나 필수 자료가 빠졌어요. 표시된 항목을 확인해 주세요.',
};
