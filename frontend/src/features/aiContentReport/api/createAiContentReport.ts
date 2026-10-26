import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';
import { useAuthStore } from '@/store/authStore';

import type { AiContentReportRequest } from '../aiContentReport';

/** 서버 ContentReportResponse 중 화면에서 쓰는 값. 처음 신고는 201, 같은 대상 재신고는 200 + duplicate:true. */
export interface AiContentReportResult {
  reportId: number;
  status: string;
  createdAt: string;
  duplicate: boolean;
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
 * AI 내용 신고를 보낸다(BE-019, docs/API.md "콘텐츠 신고 접수").
 * AI_CONTENT_REPORT_ENABLED 가 false 인 동안에는 화면에서 부르지 않는다.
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
