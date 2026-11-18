/**
 * 아파트 수동 등록 화면 진입·복귀 계약(ADMIN-FE-001 정본, 225 미매칭·227 재연결 화면이 그대로 씀).
 *
 * 진입: 225(미매칭)·227(재연결)이 buildApartmentRegisterUrl(prefill, returnTo) 로 `/apartments/new?...` 를 만들어
 *       navigate 합니다. 등록 화면은 returnTo 경로로 돌아갈 화면 이름을 고릅니다(classifyReturnTo).
 * 복귀: 등록 화면이 등록(또는 "이 단지 사용") 뒤 buildReturnUrl(returnTo, id) 로 돌아가고,
 *       225 는 parseLinkApartmentId(search) 로 id 를 읽은 뒤 replace 로 주소에서 지웁니다.
 * 열린 리다이렉트를 막으려고 returnTo 는 `/transactions/` 로 시작하는 앱 내부 경로만 받습니다.
 * 경로는 라우터 기준(basename `/admin` 제외)입니다.
 */
export interface ApartmentRegisterPrefill {
  name?: string;
  address?: string;
  legalDongCode?: string;
  dongName?: string;
  aptSeq?: string;
}

export const REGISTER_PATH = '/apartments/new';
export const RETURN_TO_PREFIX = '/transactions/';
export const LINK_APARTMENT_ID_PARAM = 'linkApartmentId';

const PREFILL_LIMITS = { name: 200, address: 300, dongName: 50, aptSeq: 20 } as const;
const LEGAL_DONG_CODE_PATTERN = /^[0-9]{10}$/;
const MAX_RETURN_TO_LENGTH = 2000;

/** `/transactions/` 로 시작하는 앱 내부 경로만 허용. 아니면 null */
export function sanitizeReturnTo(value: string | null | undefined): string | null {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  if (trimmed.length === 0 || trimmed.length > MAX_RETURN_TO_LENGTH) return null;
  if (!trimmed.startsWith(RETURN_TO_PREFIX)) return null;
  // 스킴·프로토콜 상대 주소(//)·역슬래시·상위 경로·제어 문자는 거부
  if (trimmed.includes('//') || trimmed.includes('\\')) return null;
  if (/(^|\/)\.\.?(\/|$|\?|#)/.test(trimmed)) return null;
  if (/[\u0000-\u001f\u007f]/.test(trimmed)) return null;
  return trimmed;
}

export function buildApartmentRegisterUrl(
  prefill: ApartmentRegisterPrefill,
  returnTo?: string,
): string {
  const params = new URLSearchParams();
  const safeReturnTo = sanitizeReturnTo(returnTo);
  if (safeReturnTo) params.set('returnTo', safeReturnTo);
  for (const key of ['name', 'address', 'legalDongCode', 'dongName', 'aptSeq'] as const) {
    const value = prefill[key]?.trim();
    if (value) params.set(key, value);
  }
  const query = params.toString();
  return query ? `${REGISTER_PATH}?${query}` : REGISTER_PATH;
}

function readLimited(params: URLSearchParams, key: keyof typeof PREFILL_LIMITS) {
  const value = params.get(key)?.trim();
  return value ? value.slice(0, PREFILL_LIMITS[key]) : undefined;
}

export function parseApartmentRegisterParams(search: string): {
  prefill: ApartmentRegisterPrefill;
  returnTo: string | null;
} {
  const params = new URLSearchParams(search);
  const prefill: ApartmentRegisterPrefill = {};
  const name = readLimited(params, 'name');
  const address = readLimited(params, 'address');
  const dongName = readLimited(params, 'dongName');
  const aptSeq = readLimited(params, 'aptSeq');
  const legalDongCode = params.get('legalDongCode')?.trim();
  if (name) prefill.name = name;
  if (address) prefill.address = address;
  if (dongName) prefill.dongName = dongName;
  if (aptSeq) prefill.aptSeq = aptSeq;
  if (legalDongCode && LEGAL_DONG_CODE_PATTERN.test(legalDongCode))
    prefill.legalDongCode = legalDongCode;
  return { prefill, returnTo: sanitizeReturnTo(params.get('returnTo')) };
}

/** 복귀 주소: returnTo 의 기존 쿼리·해시를 유지하고 linkApartmentId 를 설정(있으면 교체) */
export function buildReturnUrl(returnTo: string, apartmentId: number): string {
  const url = new URL(returnTo, 'http://admin.invalid');
  url.searchParams.set(LINK_APARTMENT_ID_PARAM, String(apartmentId));
  return `${url.pathname}${url.search}${url.hash}`;
}

/** 돌아갈 화면 종류(문구 고르기용). 경로가 아래 접두와 같거나 그 하위면 해당 화면 */
export type RegisterReturnScreen = 'UNMATCHED' | 'LINK_REVIEW' | 'OTHER';

const RETURN_SCREEN_PATHS: readonly [string, RegisterReturnScreen][] = [
  ['/transactions/unmatched', 'UNMATCHED'],
  ['/transactions/matches', 'LINK_REVIEW'],
];

/** sanitizeReturnTo 를 통과한 returnTo → 돌아갈 화면 종류. 모르는 경로면 'OTHER'(중립 문구) */
export function classifyReturnTo(returnTo: string): RegisterReturnScreen {
  const { pathname } = new URL(returnTo, 'http://admin.invalid');
  for (const [prefix, screen] of RETURN_SCREEN_PATHS) {
    if (pathname === prefix || pathname.startsWith(`${prefix}/`)) return screen;
  }
  return 'OTHER';
}

/** 225 복귀 화면에서 읽는 등록·선택된 아파트 id. 양의 정수가 아니면 null */
export function parseLinkApartmentId(search: string): number | null {
  const value = new URLSearchParams(search).get(LINK_APARTMENT_ID_PARAM);
  if (!value || !/^[1-9][0-9]{0,15}$/.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}
