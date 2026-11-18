import { reportRetryErrorMessage } from '@/features/aiGeneration/aiGeneration';
import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class ReportRetryApiError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'ReportRetryApiError';
    this.code = code;
  }
}

/**
 * 실패한 리포트의 재생성을 요청한다(스터디장, AI-014 P11-D1). 202(새로 시작)와 200(이미 진행 중) 모두 성공이다.
 * 재요청 횟수 상한은 없고 서버가 모두 기록한다.
 */
export async function requestReportRetry(reportId: number): Promise<void> {
  if (!Number.isSafeInteger(reportId) || reportId < 1) {
    throw new ReportRetryApiError('COMMON_INVALID_REQUEST', '올바른 리포트 번호가 아니에요.');
  }

  let response: Response;
  try {
    response = await authenticatedFetch(`/api/v1/reports/${reportId}/retry`, {
      method: 'POST',
      headers: { Accept: 'application/json' },
    });
  } catch (error) {
    rethrowSessionFailure(error);
    throw new ReportRetryApiError('NETWORK_ERROR', '네트워크 연결을 확인한 뒤 다시 시도해 주세요.');
  }

  const body = (await response.json().catch(() => null)) as ApiEnvelope<unknown> | null;
  if (!response.ok || !body?.success) {
    const code = body?.code ?? 'UNKNOWN';
    throw new ReportRetryApiError(code, reportRetryErrorMessage(code));
  }
}
