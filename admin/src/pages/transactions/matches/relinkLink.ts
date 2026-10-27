import { RELINK_TARGET_TYPES, type RelinkTargetType } from '@/api/relinks';
import { sanitizeReturnTo } from '@/pages/apartments/registerLink';

/**
 * 재연결 화면 진입 계약(ADMIN-FE-003 정본, 225 미매칭 화면이 그대로 씀).
 *
 * 225 → 227: 207 적용 409(MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED·MATCH_RULE_CONFLICT)의 data.relinkRequest 를
 *   relinkPrefillFromRequest 로 바꾼 뒤 buildRelinkUrl(prefill, { from: 'unmatched', returnTo: 현재 225 URL }) 로 navigate.
 * 227 화면: parseRelinkParams(location.search) 로 읽습니다. 잘못된 값은 그 항목만 무시하고,
 *   fromYm·toYm·reason 은 읽지 않습니다(기간은 재판정일 때 화면에서, 사유는 관리자가 입력).
 * 경로는 라우터 기준(basename `/admin` 제외)입니다.
 */
export const RELINK_PATH = '/transactions/matches/relink';

const APT_SEQ_MAX = 20;
const APT_DONG_MAX = 30;
const POSITIVE_ID = /^[1-9][0-9]{0,15}$/;

export type RelinkScopeChoice = { kind: 'COMPLEX' } | { kind: 'DONG'; aptDong: string };
export type RelinkEntry = 'unmatched' | 'review' | 'history';

export interface RelinkPrefill {
  aptSeq?: string;
  scope?: RelinkScopeChoice;
  type?: RelinkTargetType;
  apartmentId?: number;
  ruleId?: number;
}

const ENTRIES: readonly RelinkEntry[] = ['unmatched', 'review', 'history'];

function parseId(value: string | null): number | undefined {
  if (!value || !POSITIVE_ID.test(value)) return undefined;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : undefined;
}

function isPositiveInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0;
}

/** 목표 종류에 필요 없는 값은 버립니다. 종류가 없으면 대상 아파트(후보 미리 선택)만 남깁니다. */
function keepNeeded(prefill: RelinkPrefill): RelinkPrefill {
  const next: RelinkPrefill = { ...prefill };
  const needsApartment =
    next.type === undefined || next.type === 'RULE_APPLY' || next.type === 'RULE_UPDATE';
  const needsRule = next.type === 'RULE_UPDATE' || next.type === 'RULE_RELEASE';
  if (!needsApartment) delete next.apartmentId;
  if (!needsRule) delete next.ruleId;
  return next;
}

export function buildRelinkUrl(
  prefill: RelinkPrefill,
  options: { from?: RelinkEntry; returnTo?: string } = {},
): string {
  const clean = keepNeeded(prefill);
  const params = new URLSearchParams();
  const aptSeq = clean.aptSeq?.trim();
  if (aptSeq && aptSeq.length <= APT_SEQ_MAX) params.set('aptSeq', aptSeq);
  if (clean.scope?.kind === 'COMPLEX') params.set('scope', 'COMPLEX');
  if (clean.scope?.kind === 'DONG') {
    const aptDong = clean.scope.aptDong.trim();
    if (aptDong && aptDong.length <= APT_DONG_MAX) {
      params.set('scope', 'DONG');
      params.set('aptDong', aptDong);
    }
  }
  if (clean.type) params.set('type', clean.type);
  if (clean.ruleId !== undefined && isPositiveInteger(clean.ruleId))
    params.set('ruleId', String(clean.ruleId));
  if (clean.apartmentId !== undefined && isPositiveInteger(clean.apartmentId))
    params.set('apartmentId', String(clean.apartmentId));
  if (options.from) params.set('from', options.from);
  const returnTo = sanitizeReturnTo(options.returnTo);
  if (returnTo) params.set('returnTo', returnTo);
  const query = params.toString();
  return query ? `${RELINK_PATH}?${query}` : RELINK_PATH;
}

export function parseRelinkParams(search: string): {
  prefill: RelinkPrefill;
  from: RelinkEntry | null;
  returnTo: string | null;
} {
  const params = new URLSearchParams(search);
  const prefill: RelinkPrefill = {};
  const aptSeq = params.get('aptSeq')?.trim();
  if (aptSeq && aptSeq.length <= APT_SEQ_MAX) prefill.aptSeq = aptSeq;
  const scope = params.get('scope');
  if (scope === 'COMPLEX') prefill.scope = { kind: 'COMPLEX' };
  if (scope === 'DONG') {
    const aptDong = params.get('aptDong')?.trim();
    if (aptDong && aptDong.length <= APT_DONG_MAX) prefill.scope = { kind: 'DONG', aptDong };
  }
  const type = params.get('type');
  if (type && (RELINK_TARGET_TYPES as readonly string[]).includes(type))
    prefill.type = type as RelinkTargetType;
  const apartmentId = parseId(params.get('apartmentId'));
  if (apartmentId !== undefined) prefill.apartmentId = apartmentId;
  const ruleId = parseId(params.get('ruleId'));
  if (ruleId !== undefined) prefill.ruleId = ruleId;
  const from = params.get('from');
  return {
    prefill: keepNeeded(prefill),
    from: from && (ENTRIES as readonly string[]).includes(from) ? (from as RelinkEntry) : null,
    returnTo: sanitizeReturnTo(params.get('returnTo')),
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * 207·226 409 data.relinkRequest → prefill. 모양이 다르면 null.
 * aptDong '' → 단지 전체(COMPLEX), 그 외 → 특정 동(DONG). 기간·사유는 옮기지 않습니다.
 */
export function relinkPrefillFromRequest(relinkRequest: unknown): RelinkPrefill | null {
  if (!isRecord(relinkRequest)) return null;
  const { aptSeq, aptDong, target } = relinkRequest;
  if (typeof aptSeq !== 'string') return null;
  const seq = aptSeq.trim();
  if (!seq || seq.length > APT_SEQ_MAX) return null;
  if (aptDong !== undefined && aptDong !== null && typeof aptDong !== 'string') return null;
  const dong = typeof aptDong === 'string' ? aptDong.trim() : '';
  if (dong.length > APT_DONG_MAX) return null;
  if (!isRecord(target) || typeof target.type !== 'string') return null;
  if (!(RELINK_TARGET_TYPES as readonly string[]).includes(target.type)) return null;
  const type = target.type as RelinkTargetType;
  const { apartmentId, ruleId } = target;
  if (apartmentId !== undefined && apartmentId !== null && !isPositiveInteger(apartmentId))
    return null;
  if (ruleId !== undefined && ruleId !== null && !isPositiveInteger(ruleId)) return null;
  const needsApartment = type === 'RULE_APPLY' || type === 'RULE_UPDATE';
  const needsRule = type === 'RULE_UPDATE' || type === 'RULE_RELEASE';
  if (needsApartment && !isPositiveInteger(apartmentId)) return null;
  if (needsRule && !isPositiveInteger(ruleId)) return null;
  const prefill: RelinkPrefill = {
    aptSeq: seq,
    scope: dong ? { kind: 'DONG', aptDong: dong } : { kind: 'COMPLEX' },
    type,
  };
  if (needsApartment) prefill.apartmentId = apartmentId as number;
  if (needsRule) prefill.ruleId = ruleId as number;
  return prefill;
}
