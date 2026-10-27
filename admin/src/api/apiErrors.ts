import { ApiError, ForbiddenError, SessionExpiredError } from './client';

/**
 * 관리자 화면 공용 오류 판별·문구·폼 매핑(ADMIN-FE-001 공통 기반, 225·227 재사용).
 *
 * - 401(SessionExpiredError)은 client.ts 의 만료 처리기가 안내하므로 여기서는 문구를 만들지 않습니다(null).
 * - 403 은 서버가 권한 없음과 XSRF 불일치를 같은 COMMON_FORBIDDEN 으로 주므로 둘을 함께 안내합니다.
 * - 적재·다른 관리자 변경 실행 중 409 는 "아무것도 바뀌지 않았다"고 알리고 자동 재시도하지 않습니다.
 */
export const INGEST_RUNNING_CODES = [
  'ADMIN_APARTMENT_INGEST_RUNNING',
  'APARTMENT_MERGE_INGEST_RUNNING',
  'ADMIN_TRANSACTION_INGEST_RUNNING',
] as const;

export const FORBIDDEN_MUTATION_MESSAGE =
  '권한이 없거나 보안 토큰이 맞지 않아요. 새로고침 후 다시 시도해 주세요.';
/** 조회(GET) 403 문구. 재시도 안내 없음 */
export const FORBIDDEN_QUERY_MESSAGE = '권한이 없어요.';
export const INGEST_RUNNING_MESSAGE =
  '적재 또는 다른 관리자 작업이 실행 중이라 저장하지 않았어요. 아무것도 바뀌지 않았어요. 끝난 뒤 다시 시도해 주세요.';
export const NETWORK_ERROR_MESSAGE =
  '서버에 연결하지 못했어요. 네트워크 상태를 확인한 뒤 다시 시도해 주세요.';
export const UNKNOWN_ERROR_MESSAGE = '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.';

export function hasErrorCode(error: unknown, code: string): boolean {
  return error instanceof ApiError && error.code === code;
}

export function isIngestRunningError(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    error.code !== null &&
    (INGEST_RUNNING_CODES as readonly string[]).includes(error.code)
  );
}

export function isSessionExpiredError(error: unknown): boolean {
  return error instanceof SessionExpiredError;
}

export function isForbiddenError(error: unknown): boolean {
  return error instanceof ForbiddenError || (error instanceof ApiError && error.status === 403);
}

export function isNotFoundError(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** 400 등에서 서버가 준 `{ field, reason }`. 둘 다 문자열일 때만 돌려줍니다. */
export function getValidationError(error: unknown): { field: string; reason: string } | null {
  if (!(error instanceof ApiError) || !isRecord(error.data)) return null;
  const { field, reason } = error.data;
  if (typeof field !== 'string' || typeof reason !== 'string') return null;
  return { field, reason };
}

/** 오류 코드가 같을 때만 서버 data 를 돌려줍니다(형태 검사는 부르는 쪽 몫). */
export function getErrorData<T>(error: unknown, code: string): T | null {
  if (!hasErrorCode(error, code)) return null;
  const { data } = error as ApiError;
  return data === null || data === undefined ? null : (data as T);
}

/**
 * 화면에 띄울 오류 문구. 세션 만료면 null(안내는 client 가 1회 함).
 * `overrides[code]` 가 있으면 그 문구를 먼저 씁니다.
 */
export function describeApiError(
  error: unknown,
  overrides: Record<string, string> = {},
): string | null {
  if (error instanceof SessionExpiredError) return null;
  if (error instanceof ApiError) {
    if (error.code && overrides[error.code]) return overrides[error.code];
    if (isForbiddenError(error)) return FORBIDDEN_MUTATION_MESSAGE;
    if (isIngestRunningError(error)) return INGEST_RUNNING_MESSAGE;
    return error.message || UNKNOWN_ERROR_MESSAGE;
  }
  // fetch 자체가 실패하면(서버 꺼짐·네트워크 끊김) 브라우저가 TypeError 를 던집니다.
  if (error instanceof TypeError) return NETWORK_ERROR_MESSAGE;
  return UNKNOWN_ERROR_MESSAGE;
}

/**
 * 조회(GET) 실패 문구. 조회 403 은 보안 토큰과 무관하고 다시 시도해도 같으므로 "권한이 없어요"만 안내합니다
 * (재시도 버튼을 붙이지 않음 — QueryErrorResult 와 같은 기준). 그 밖은 describeApiError 와 같습니다.
 */
export function describeQueryError(
  error: unknown,
  overrides: Record<string, string> = {},
): string | null {
  if (isForbiddenError(error)) return FORBIDDEN_QUERY_MESSAGE;
  return describeApiError(error, overrides);
}

/**
 * 서버 필드 오류를 Ant Design `form.setFields` 입력으로 바꿉니다.
 * 폼에 없는 필드이거나 field 가 없으면 빈 배열 → 화면이 폼 상단 경고로 보여 줍니다.
 */
export function toFormFieldErrors(
  error: unknown,
  knownFields: readonly string[],
): { name: string; errors: string[] }[] {
  const validation = getValidationError(error);
  if (!validation || !knownFields.includes(validation.field)) return [];
  return [{ name: validation.field, errors: [validation.reason] }];
}
