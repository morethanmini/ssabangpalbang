import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import { publicationErrorMessage, type ReportPublication } from '../publication';

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class ReportPublicationApiError extends Error {
  code: string;

  constructor(code: string) {
    super(publicationErrorMessage(code));
    this.name = 'ReportPublicationApiError';
    this.code = code;
  }
}

export const reportPublicationQueryKey = (publicationId: number) =>
  ['report-publication', publicationId] as const;

/** GET /api/v1/report-publications/{publicationId} — 로그인 회원 누구나. 철회됐으면 404. */
export async function getReportPublication(publicationId: number): Promise<ReportPublication> {
  if (!Number.isSafeInteger(publicationId) || publicationId < 1) {
    throw new ReportPublicationApiError('REPORT_NOT_FOUND');
  }

  let response: Response;
  try {
    response = await authenticatedFetch(`/api/v1/report-publications/${publicationId}`, {
      method: 'GET',
      headers: { Accept: 'application/json' },
    });
  } catch (error) {
    rethrowSessionFailure(error);
    throw new ReportPublicationApiError('COMMON_NETWORK_ERROR');
  }
  const body = (await response.json().catch(() => null)) as ApiEnvelope<ReportPublication> | null;

  if (!response.ok || !body?.success || body.data === null) {
    throw new ReportPublicationApiError(body?.code ?? 'UNKNOWN');
  }
  return body.data;
}
