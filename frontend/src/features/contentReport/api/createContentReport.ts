import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';
import { useAuthStore } from '@/store/authStore';

import type { AdReportReason } from '@/features/advertising/adModel';

import { sponsoredContentReportRequest, type ContentReportRequest } from '../contentReport';

/** 서버 ContentReportResponse 중 화면에서 쓰는 값. 처음 신고는 201, 같은 대상 재신고는 200 + duplicate:true. */
export interface ContentReportResult {
  reportId: number;
  status: string;
  createdAt: string;
  duplicate: boolean;
}

/** code 는 서버 오류 코드(예: CONTENT_REPORT_TARGET_NOT_FOUND). 화면 문구는 contentReportErrorMessage 로 정한다. */
export class ContentReportError extends Error {
  constructor(
    public readonly code: string,
    message: string,
  ) {
    super(message);
    this.name = 'ContentReportError';
  }
}

/**
 * 신고를 보낸다(BE-019, docs/API.md "콘텐츠 신고 접수").
 * CONTENT_REPORT_ENABLED 가 false 인 동안에는 화면에서 부르지 않는다.
 * 성공 응답을 받았을 때만 resolve 한다(실패를 성공처럼 보이게 하지 않는다).
 */
export async function createContentReport(
  request: ContentReportRequest,
): Promise<ContentReportResult> {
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
    throw new ContentReportError('NETWORK_ERROR', '네트워크 연결을 확인해 주세요.');
  }

  const body = (await response.json().catch(() => null)) as {
    success?: boolean;
    code?: string;
    message?: string;
    data?: ContentReportResult | null;
  } | null;

  if (!response.ok || !body?.success || !body.data) {
    throw new ContentReportError(
      body?.code ?? 'CONTENT_REPORT_FAILED',
      body?.message || '신고를 보내지 못했어요. 다시 시도해 주세요.',
    );
  }
  return body.data;
}

/** 광고 카드 신고(BE-043). 서버가 접수했을 때만 resolve 한다. */
export async function reportSponsoredContent(request: {
  contentId: string;
  reason: AdReportReason;
}): Promise<void> {
  const body = sponsoredContentReportRequest(request.contentId, request.reason);
  if (!body) throw new ContentReportError('CONTENT_REPORT_TARGET_NOT_FOUND', '신고할 광고를 찾지 못했어요.');
  await createContentReport(body);
}
