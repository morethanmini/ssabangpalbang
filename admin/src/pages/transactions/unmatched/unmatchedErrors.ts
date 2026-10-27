import { describeApiError, getErrorData, getValidationError, hasErrorCode } from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import { buildRelinkUrl, relinkPrefillFromRequest } from '@/pages/transactions/matches/relinkLink';

import {
  EXCLUSION_COPY,
  LINK_COPY,
  RESULT_COPY,
  RULES_COPY,
  complexExistingCopy,
  targetGoneCopy,
} from './copy';
import { RECOLLECT_REJECTED_CAUSE_LABELS } from './labels';
import type { LinkScope } from './unmatchedFilters';

/**
 * 207 오류 → 화면 문구·칸 오류·227 재연결 이동 주소.
 * 실행 중 409(ADMIN_TRANSACTION_INGEST_RUNNING)는 224 기본 문구("…아무것도 바뀌지 않았어요…")를 그대로 씁니다.
 */
const RECOLLECT_REJECTED_DEFAULT = '재수집 실행이 거절됐어요';

export const UNMATCHED_ERROR_OVERRIDES: Record<string, string> = {
  MATCH_RULE_NOTHING_TO_COVER: `${LINK_COPY.nothingToCover} 다시 미리보기 해 주세요.`,
  MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED: `${RESULT_COPY.existingAfter}. 재연결 화면에서 저장 거래와 함께 옮겨 주세요.`,
  MATCH_RULE_CONFLICT: `${RESULT_COPY.conflictAfter}. 규칙 변경은 재연결 화면에서 해요.`,
  MATCH_RULE_NOT_FOUND: RULES_COPY.notFound,
  EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED: complexExistingCopy(null),
  EXCLUSION_NOT_FOUND: EXCLUSION_COPY.releaseNotFound,
  INGEST_GAP_NOT_FOUND: EXCLUSION_COPY.gapGone,
  APARTMENT_NOT_FOUND: targetGoneCopy('?'),
  ADMIN_TRANSACTION_RECOLLECT_REJECTED: RECOLLECT_REJECTED_DEFAULT,
};

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** 409 ADMIN_TRANSACTION_RECOLLECT_REJECTED → cause 라벨(모르는 코드는 코드 그대로) */
export function recollectRejectedMessage(error: unknown): string | null {
  if (!hasErrorCode(error, 'ADMIN_TRANSACTION_RECOLLECT_REJECTED')) return null;
  const data = getErrorData<unknown>(error, 'ADMIN_TRANSACTION_RECOLLECT_REJECTED');
  const cause = isRecord(data) && typeof data.cause === 'string' ? data.cause : null;
  if (!cause) return RECOLLECT_REJECTED_DEFAULT;
  return RECOLLECT_REJECTED_CAUSE_LABELS[cause] ?? `${RECOLLECT_REJECTED_DEFAULT}(${cause})`;
}

/** 409 EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED 의 저장 거래 수 */
export function exclusionExistingCount(error: unknown): number | null {
  const data = getErrorData<unknown>(error, 'EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED');
  return isRecord(data) && typeof data.existingTransactions === 'number'
    ? data.existingTransactions
    : null;
}

/**
 * 변경·미리보기 오류 → 화면 상단 문구(세션 만료는 null).
 * 칸 오류로 보여 줄 수 있는 400 은 부르는 쪽이 to*FieldErrors 를 먼저 씁니다.
 */
export function describeUnmatchedError(error: unknown): string | null {
  if (hasErrorCode(error, 'APARTMENT_NOT_FOUND')) {
    const data = getErrorData<unknown>(error, 'APARTMENT_NOT_FOUND');
    const id = isRecord(data) && typeof data.apartmentId === 'number' ? data.apartmentId : '?';
    return targetGoneCopy(id);
  }
  if (hasErrorCode(error, 'EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED'))
    return complexExistingCopy(exclusionExistingCount(error));
  const rejected = recollectRejectedMessage(error);
  if (rejected) return rejected;
  const validation = getValidationError(error);
  if (validation && error instanceof ApiError && error.status === 400) return validation.reason;
  return describeApiError(error, UNMATCHED_ERROR_OVERRIDES);
}

function fieldErrors<F extends string>(
  error: unknown,
  map: Readonly<Record<string, F>>,
): Partial<Record<F, string>> {
  if (!(error instanceof ApiError) || error.status !== 400) return {};
  const validation = getValidationError(error);
  if (!validation) return {};
  const name = map[validation.field];
  return name ? ({ [name]: validation.reason } as Partial<Record<F, string>>) : {};
}

/** 규칙 폼: aptDong → 동 칸, apartmentId → 대상 칸, aptSeq·그 밖은 상단({}) */
export function toLinkFieldErrors(error: unknown) {
  return fieldErrors(error, { aptDong: 'aptDong', apartmentId: 'apartmentId' } as const);
}

/** 제외 폼: reason·aptDong → 칸, scope·gapId·aptSeq 는 상단 */
export function toExclusionFieldErrors(error: unknown) {
  return fieldErrors(error, { reason: 'reason', aptDong: 'aptDong' } as const);
}

/** 재수집: lawdCodes·fromYm → 칸(toYm 오류도 서버는 fromYm 으로 줌) */
export function toRecollectFieldErrors(error: unknown) {
  return fieldErrors(error, { lawdCodes: 'lawdCodes', fromYm: 'fromYm', toYm: 'toYm' } as const);
}

/**
 * 409 → 227 재연결 화면 주소.
 * - MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED·MATCH_RULE_CONFLICT: data.relinkRequest → prefill(모양이 다르면 aptSeq·범위만)
 * - EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED: relinkRequest 가 없어 aptSeq·범위만(목표는 관리자가 고름)
 * - 그 밖: null
 */
export function relinkUrlFromError(
  error: unknown,
  context: { aptSeq: string; scope: LinkScope | null },
  returnTo: string | null,
): string | null {
  const options = { from: 'unmatched' as const, returnTo: returnTo ?? undefined };
  const fallback = () =>
    buildRelinkUrl({ aptSeq: context.aptSeq, scope: context.scope ?? undefined }, options);
  for (const code of ['MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED', 'MATCH_RULE_CONFLICT']) {
    if (!hasErrorCode(error, code)) continue;
    const data = getErrorData<unknown>(error, code);
    const prefill = relinkPrefillFromRequest(isRecord(data) ? data.relinkRequest : null);
    return prefill ? buildRelinkUrl(prefill, options) : fallback();
  }
  if (hasErrorCode(error, 'EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED')) return fallback();
  return null;
}
