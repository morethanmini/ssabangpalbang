/**
 * 관리자 웹 공통 API 클라이언트. 모든 관리자 API 요청은 여기를 지나갑니다.
 *
 * - 인증: 관리자 전용 세션 쿠키(BE-071). 앱 토큰(Bearer)은 쓰지 않습니다 → credentials: 'include'
 * - 응답: 백엔드 공통 형식 { success, code, message, data } 를 풀어 data 만 돌려줍니다.
 * - 401 은 세션 만료로 보고 등록된 처리기(로그인 화면 이동·캐시 비우기)를 한 번만 부릅니다.
 * - 403 은 권한 없음, 그 외 오류는 서버 code·message 를 담은 ApiError 로 던집니다.
 * - 쿠키 세션의 CSRF 방어: XSRF-TOKEN 쿠키가 있으면 변경 요청에 X-XSRF-TOKEN 헤더로 실어 보냅니다
 *   (Spring CookieCsrfTokenRepository 기본 이름. BE-071 확정 시 맞춰 조정).
 */
export const API_BASE = '/api/v1/admin';

export class ApiError extends Error {
  readonly status: number;
  readonly code: string | null;
  /** 실패 응답의 서버 data(필드 오류·중복 후보 등). 없으면 null */
  readonly data: unknown;

  constructor(status: number, code: string | null, message: string, data: unknown = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.data = data;
  }
}

/** 401 — 로그인 안 됨·세션 만료·세션 회수 */
export class SessionExpiredError extends ApiError {
  constructor(code: string | null, message: string, data: unknown = null) {
    super(401, code, message, data);
    this.name = 'SessionExpiredError';
  }
}

/** 403 — 로그인은 됐지만 이 기능 권한이 없음 */
export class ForbiddenError extends ApiError {
  constructor(code: string | null, message: string, data: unknown = null) {
    super(403, code, message, data);
    this.name = 'ForbiddenError';
  }
}

let unauthorizedHandler: (() => void) | null = null;

/** AuthProvider 가 세션 만료 시 할 일을 꽂아 둡니다. */
export function setUnauthorizedHandler(handler: (() => void) | null) {
  unauthorizedHandler = handler;
}

type Query = Record<string, string | number | boolean | null | undefined>;

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  query?: Query;
  body?: unknown;
  signal?: AbortSignal;
  /** 로그인·내 정보 확인처럼 401 이 정상 흐름인 요청은 만료 처리기를 부르지 않습니다. */
  skipUnauthorizedHandler?: boolean;
}

interface ApiEnvelope<T> {
  success: boolean;
  code?: string | null;
  message?: string | null;
  data?: T;
}

function buildUrl(path: string, query?: Query): string {
  const url = new URL(API_BASE + path, window.location.origin);
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== '')
      url.searchParams.set(key, String(value));
  }
  return url.pathname + url.search;
}

function readCookie(name: string): string | null {
  const match = document.cookie.split('; ').find((entry) => entry.startsWith(`${name}=`));
  return match ? decodeURIComponent(match.slice(name.length + 1)) : null;
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = options.method ?? 'GET';
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') {
    const csrf = readCookie('XSRF-TOKEN');
    if (csrf) headers['X-XSRF-TOKEN'] = csrf;
  }

  const response = await fetch(buildUrl(path, options.query), {
    method,
    headers,
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
    credentials: 'include',
    signal: options.signal,
  });

  return unwrap<T>(response, options.skipUnauthorizedHandler);
}

async function unwrap<T>(response: Response, skipUnauthorizedHandler = false): Promise<T> {
  const envelope = (await response.json().catch(() => null)) as ApiEnvelope<T> | null;
  const code = envelope?.code ?? null;
  const message = envelope?.message || '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.';
  const errorData: unknown = envelope?.data ?? null;

  if (response.status === 401) {
    if (!skipUnauthorizedHandler) unauthorizedHandler?.();
    throw new SessionExpiredError(code, envelope?.message || '로그인이 필요해요.', errorData);
  }
  if (response.status === 403) {
    throw new ForbiddenError(
      code,
      envelope?.message || '이 기능을 사용할 권한이 없어요.',
      errorData,
    );
  }
  if (!response.ok || !envelope?.success) {
    throw new ApiError(response.status, code, message, errorData);
  }
  return envelope.data as T;
}

/** Authenticated same-origin image response; 401/403 follow the same path as JSON requests. */
export async function requestBlob(path: string, signal?: AbortSignal): Promise<Blob> {
  const response = await fetch(buildUrl(path), {
    headers: { Accept: 'image/png,image/jpeg' },
    credentials: 'include',
    cache: 'no-store',
    signal,
  });
  if (!response.ok) return unwrap<never>(response);
  const type = response.headers.get('Content-Type')?.split(';')[0];
  if (type !== 'image/png' && type !== 'image/jpeg')
    throw new ApiError(502, null, '사진 응답을 확인할 수 없어요.');
  const length = Number(response.headers.get('Content-Length') ?? 0);
  if (!Number.isFinite(length) || length > 10 * 1024 * 1024)
    throw new ApiError(413, null, '사진이 너무 커서 불러올 수 없어요.');
  const blob = await response.blob();
  if (blob.size < 1 || blob.size > 10 * 1024 * 1024)
    throw new ApiError(413, null, '사진 크기를 확인해 주세요.');
  return blob;
}
