import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import type { MySanctions } from '../sanction';

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class SanctionApiError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'SanctionApiError';
    this.code = code;
  }
}

/** 내 제재 조회(BE-025). 본인 것만 오고, 내부 메모·처리 관리자·신고자 정보는 없다. */
export async function getMySanctions(): Promise<MySanctions> {
  let response: Response;
  try {
    response = await authenticatedFetch('/api/v1/members/me/sanctions');
  } catch (error) {
    rethrowSessionFailure(error);
    throw new SanctionApiError('COMMON_NETWORK_ERROR', '네트워크 연결을 확인해 주세요.');
  }
  let payload: ApiEnvelope<MySanctions> | null = null;
  try {
    payload = (await response.json()) as ApiEnvelope<MySanctions>;
  } catch {
    payload = null;
  }
  if (!response.ok || !payload?.success || !payload.data) {
    throw new SanctionApiError(payload?.code ?? 'UNKNOWN', '제재 내역을 불러오지 못했어요.');
  }
  return {
    restrictedUntil: payload.data.restrictedUntil ?? null,
    sanctions: Array.isArray(payload.data.sanctions) ? payload.data.sanctions : [],
  };
}
