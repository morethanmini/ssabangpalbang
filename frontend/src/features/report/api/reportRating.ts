import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import { type ReportRanking, type ReportRating, ratingErrorMessage } from '../reportRating';

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class ReportRatingApiError extends Error {
  code: string;

  constructor(code: string) {
    super(ratingErrorMessage(code));
    this.name = 'ReportRatingApiError';
    this.code = code;
  }
}

export const reportRatingQueryKey = (publicationId: number) =>
  ['report-publication', publicationId, 'rating'] as const;

export interface RankingScope {
  cityCode: string | null;
  districtCode: string | null;
}

export const reportRankingQueryKey = (scope: RankingScope) =>
  ['report-publication', 'rankings', scope.cityCode, scope.districtCode] as const;

async function request<T>(path: string, init: RequestInit): Promise<T> {
  let response: Response;
  try {
    response = await authenticatedFetch(path, {
      ...init,
      headers: { Accept: 'application/json', ...init.headers },
    });
  } catch (error) {
    rethrowSessionFailure(error);
    throw new ReportRatingApiError('COMMON_NETWORK_ERROR');
  }
  const body = (await response.json().catch(() => null)) as ApiEnvelope<T> | null;

  if (!response.ok || !body?.success || body.data === null) {
    throw new ReportRatingApiError(body?.code ?? 'UNKNOWN');
  }
  return body.data;
}

/** GET /api/v1/report-publications/rankings - 시도·시군구를 비우면 전체. */
export function getReportRanking(scope: RankingScope): Promise<ReportRanking> {
  const params = new URLSearchParams();
  if (scope.cityCode) params.set('cityCode', scope.cityCode);
  if (scope.districtCode) params.set('districtCode', scope.districtCode);
  const query = params.toString();
  return request(`/api/v1/report-publications/rankings${query ? `?${query}` : ''}`, {
    method: 'GET',
  });
}

export function getReportRating(publicationId: number): Promise<ReportRating> {
  return request(`/api/v1/report-publications/${publicationId}/rating`, { method: 'GET' });
}

export function rateReport(publicationId: number, score: number): Promise<ReportRating> {
  return request(`/api/v1/report-publications/${publicationId}/rating`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ score }),
  });
}

export function unrateReport(publicationId: number): Promise<ReportRating> {
  return request(`/api/v1/report-publications/${publicationId}/rating`, { method: 'DELETE' });
}
