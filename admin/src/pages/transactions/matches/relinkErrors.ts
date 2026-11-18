import {
  INGEST_RUNNING_CODES,
  describeApiError,
  getErrorData,
  getValidationError,
  hasErrorCode,
  isIngestRunningError,
} from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import type { RelinkCounts, RelinkResult, RelinkStatus } from '@/api/relinks';

import { REVIEW_COPY, RESULT_COPY, resultSuccessTitle, ruleConflictCopy } from './copy';
import { TARGET_INVALID_CAUSE_LABELS } from './labels';
import type { RelinkFormField } from './relinkForm';

/**
 * 226 재연결·검수 오류 판별·문구·폼 매핑.
 * 224 INGEST_RUNNING_CODES 에 없는 RELINK_INGEST_RUNNING 을 여기서 함께 판별합니다(224 계약은 바꾸지 않음).
 */
export const RELINK_INGEST_RUNNING_MESSAGE =
  '적재 또는 다른 관리자 작업이 실행 중이라 실행하지 않았어요. 아무것도 바뀌지 않았어요. 끝난 뒤 다시 시도해 주세요.';

export function isRelinkBlockedError(error: unknown): boolean {
  return isIngestRunningError(error) || hasErrorCode(error, 'RELINK_INGEST_RUNNING');
}

export const RELINK_ERROR_OVERRIDES: Record<string, string> = {
  RELINK_INGEST_RUNNING: RELINK_INGEST_RUNNING_MESSAGE,
  ...Object.fromEntries(INGEST_RUNNING_CODES.map((code) => [code, RELINK_INGEST_RUNNING_MESSAGE])),
  RELINK_HISTORY_NOT_RETRYABLE: '이미 완료된 이력이에요.',
  RELINK_HISTORY_NOT_FOUND: '재연결 이력을 찾을 수 없어요.',
  TRANSACTION_LINK_NOT_FOUND: REVIEW_COPY.notFound,
};

/** 서버 field → 폼 칸. target.ruleId·그 밖은 칸 없음(상단 경고) */
const FIELD_MAP: Record<string, RelinkFormField> = {
  aptSeq: 'aptSeq',
  aptDong: 'aptDong',
  fromYm: 'fromYm',
  toYm: 'toYm',
  'target.type': 'targetType',
  'target.apartmentId': 'apartmentId',
  reason: 'reason',
};

/**
 * 400 COMMON_INVALID_REQUEST·RELINK_SCOPE_INVALID 의 {field, reason} → 폼 칸 오류.
 * 기간 칸이 화면에 없으면(규칙 작업) fromYm·toYm 도 상단 경고로 돌립니다. 매핑이 없으면 [].
 */
export function toRelinkFieldErrors(
  error: unknown,
  options: { periodVisible?: boolean } = {},
): { name: RelinkFormField; errors: string[] }[] {
  if (
    !hasErrorCode(error, 'COMMON_INVALID_REQUEST') &&
    !hasErrorCode(error, 'RELINK_SCOPE_INVALID')
  )
    return [];
  const validation = getValidationError(error);
  if (!validation) return [];
  const name = FIELD_MAP[validation.field];
  if (!name) return [];
  if ((name === 'fromYm' || name === 'toYm') && options.periodVisible === false) return [];
  return [{ name, errors: [validation.reason] }];
}

/** 규칙 목록을 다시 불러와야 하는 오류(규칙 없음·규칙 id 오류·규칙 충돌) */
export function needsRuleReload(error: unknown): boolean {
  if (hasErrorCode(error, 'MATCH_RULE_NOT_FOUND') || hasErrorCode(error, 'MATCH_RULE_CONFLICT'))
    return true;
  return getValidationError(error)?.field === 'target.ruleId';
}

/** 409 MATCH_RULE_CONFLICT data */
export function getRuleConflict(error: unknown): {
  ruleId: number | null;
  apartmentId: number | null;
  relinkRequest: unknown;
} | null {
  const data = getErrorData<Record<string, unknown>>(error, 'MATCH_RULE_CONFLICT');
  if (!hasErrorCode(error, 'MATCH_RULE_CONFLICT')) return null;
  const num = (value: unknown) => (typeof value === 'number' ? value : null);
  return {
    ruleId: num(data?.ruleId),
    apartmentId: num(data?.apartmentId),
    relinkRequest: data?.relinkRequest ?? null,
  };
}

/** 재시도 409 RELINK_TARGET_INVALID → cause 라벨(모르는 코드는 코드 그대로 + 서버 reason) + 새 미리보기 안내 */
export function targetInvalidMessage(error: unknown): string | null {
  if (!hasErrorCode(error, 'RELINK_TARGET_INVALID')) return null;
  const data = getErrorData<{ cause?: unknown; reason?: unknown }>(error, 'RELINK_TARGET_INVALID');
  const cause = typeof data?.cause === 'string' ? data.cause : null;
  const reason = typeof data?.reason === 'string' ? data.reason : null;
  const known = cause ? TARGET_INVALID_CAUSE_LABELS[cause] : undefined;
  const head = known ?? [cause, reason].filter(Boolean).join(': ');
  return `${head || '재연결 목표가 더 이상 유효하지 않아요'}. ${RESULT_COPY.retryTargetInvalidSuffix}`;
}

/**
 * 미리보기·실행·재시도 오류 → 화면 상단 문구(세션 만료는 null).
 * 칸 오류로 보여 줄 수 있는 400 은 부르는 쪽이 toRelinkFieldErrors 를 먼저 씁니다.
 */
export function describeRelinkError(error: unknown): string | null {
  const apartment = getErrorData<{ apartmentId?: unknown }>(error, 'APARTMENT_NOT_FOUND');
  if (hasErrorCode(error, 'APARTMENT_NOT_FOUND'))
    return `대상 아파트 #${String(apartment?.apartmentId ?? '?')}를 찾을 수 없어요. 병합·이관됐을 수 있어요.`;
  const rule = getErrorData<{ ruleId?: unknown }>(error, 'MATCH_RULE_NOT_FOUND');
  if (hasErrorCode(error, 'MATCH_RULE_NOT_FOUND'))
    return `규칙 #${String(rule?.ruleId ?? '?')}을 찾을 수 없어요. 규칙 목록을 다시 불러왔어요. 목표를 다시 확인해 주세요.`;
  const conflict = getRuleConflict(error);
  if (conflict) return ruleConflictCopy(conflict.ruleId, conflict.apartmentId);
  const targetInvalid = targetInvalidMessage(error);
  if (targetInvalid) return targetInvalid;
  const validation = getValidationError(error);
  if (validation && error instanceof ApiError && error.status === 400) return validation.reason;
  return describeApiError(error, RELINK_ERROR_OVERRIDES);
}

/** 실행 요청 결과가 불명(서버에서 실행됐을 수 있음): 네트워크 오류(TypeError)·5xx */
export function isOutcomeUnknown(error: unknown): boolean {
  if (error instanceof TypeError) return true;
  return error instanceof ApiError && error.status >= 500;
}

export type RelinkResultKind = 'success' | 'incomplete' | 'unknown';

/** 200 이어도 SUCCEEDED 가 아니면 성공이 아님 */
export function resultKind(result: Pick<RelinkResult, 'status'>): RelinkResultKind {
  if (result.status === 'SUCCEEDED') return 'success';
  if (result.status === 'PARTIAL' || result.status === 'FAILED') return 'incomplete';
  return 'unknown';
}

export function canRetry(status: RelinkStatus | string | null | undefined): boolean {
  return typeof status === 'string' && status !== 'SUCCEEDED';
}

/**
 * FAILED 이력·결과에서 정말 바뀐 것이 없는지: 규칙 변경 없음 + 판정 0 + 규칙 해제 0 + 복구 0.
 * 서버 재시도는 규칙 변경·일부 묶음이 커밋된 PARTIAL 도 목표가 무효면 FAILED 로 끝내므로 status 만으로 정하지 않습니다.
 * ruleChanged 를 모르면(실행·재시도 응답) 건수로만 봅니다.
 */
export function failedWithoutChanges(
  counts: Pick<RelinkCounts, 'scanned' | 'ruleDetached' | 'recovery'>,
  ruleChanged?: boolean,
): boolean {
  return (
    ruleChanged !== true &&
    counts.scanned === 0 &&
    counts.ruleDetached === 0 &&
    (counts.recovery?.resolved ?? 0) === 0
  );
}

/**
 * 결과·이력 상태 제목. statusUnknown 이면(재시도 409 NOT_RETRYABLE 뒤 최신 상태를 못 받음) 상태 미확인 문구.
 * FAILED 는 바뀐 것이 없을 때만 "바뀐 것이 없어요", 그 밖은 단계·건수를 보라고 안내합니다.
 */
export function relinkStatusTitle(
  input: {
    historyId: number;
    status: RelinkStatus | string;
    counts: Pick<RelinkCounts, 'scanned' | 'ruleDetached' | 'recovery'>;
    ruleChanged?: boolean;
  },
  options: { statusUnknown?: boolean } = {},
): string {
  if (options.statusUnknown) return RESULT_COPY.unknownStatus;
  switch (input.status) {
    case 'SUCCEEDED':
      return resultSuccessTitle(input.historyId);
    case 'PARTIAL':
      return RESULT_COPY.partial;
    case 'FAILED':
      return failedWithoutChanges(input.counts, input.ruleChanged)
        ? RESULT_COPY.failed
        : RESULT_COPY.failedAfterChanges;
    default:
      return RESULT_COPY.unknownStatus;
  }
}
