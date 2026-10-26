import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';
import { useAuthStore } from '@/store/authStore';

import type { AiContentReportRequest } from '../aiContentReport';

export interface AiContentReportResult {
  reportId: number;
  receivedAt: string;
  status: string;
}

export class AiContentReportError extends Error {
  constructor(
    public readonly code: string,
    message: string,
  ) {
    super(message);
    this.name = 'AiContentReportError';
  }
}

/**
 * AI 내용 신고를 보낸다(BE-019). 주소·응답은 2026-10-26 BE-019 에 제안한 모양이고,
 * 서버가 확정되면 맞춘다. AI_CONTENT_REPORT_ENABLED 가 false 인 동안에는 화면에서 부르지 않는다.
 * 성공 응답을 받았을 때만 resolve 한다(실패를 성공처럼 보이게 하지 않는다).
 */
export async function createAiContentReport(
  request: AiContentReportRequest,
): Promise<AiContentReportResult> {
  const { accessToken, sessionVersion } = useAuthStore.getState();

  let response: Response;
  try {
    response = await authenticatedFetch(
      '/api/v1/content-reports',
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(request),
      },
      {
        expectedSessionVersion: sessionVersion,
        fallbackAccessToken: accessToken ?? undefined,
      },
    );
  } catch (error) {
    rethrowSessionFailure(error);
    throw new AiContentReportError('NETWORK_ERROR', '네트워크 연결을 확인해 주세요.');
  }

  const body = (await response.json().catch(() => null)) as {
    success?: boolean;
    code?: string;
    message?: string;
    data?: AiContentReportResult | null;
  } | null;

  if (!response.ok || !body?.success || !body.data) {
    throw new AiContentReportError(
      body?.code ?? 'AI_CONTENT_REPORT_FAILED',
      body?.message || '신고를 보내지 못했어요. 다시 시도해 주세요.',
    );
  }
  return body.data;
}
