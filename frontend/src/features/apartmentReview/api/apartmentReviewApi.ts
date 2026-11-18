import type {
  ApartmentReviewExperienceType,
  ApartmentReviewPage,
  ApartmentReviewPending,
  ApartmentReviewSummary,
  ApartmentReviewUpsertRequest,
  MyApartmentReview,
} from '@/features/apartmentReview/apartmentReview';
import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

/** 아파트 리뷰 API(BE-072)와 리뷰 작성 대기(BE-073). 계약: docs/API.md "아파트 리뷰". */

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class ApartmentReviewApiError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'ApartmentReviewApiError';
    this.code = code;
  }
}

/** 리뷰 목록 한 번에 받을 건수. 서버 허용 범위는 1~50. */
export const APARTMENT_REVIEW_PAGE_SIZE = 20;

export const apartmentReviewQueryKeys = {
  all: (apartmentId: number) => ['apartment', apartmentId, 'reviews'] as const,
  summary: (apartmentId: number, experienceType: ApartmentReviewExperienceType | null) =>
    ['apartment', apartmentId, 'reviews', 'summary', experienceType ?? 'ALL'] as const,
  list: (apartmentId: number, experienceType: ApartmentReviewExperienceType | null) =>
    ['apartment', apartmentId, 'reviews', 'list', experienceType ?? 'ALL'] as const,
  mine: (apartmentId: number) => ['apartment', apartmentId, 'reviews', 'mine'] as const,
  pendings: ['member', 'me', 'apartment-review-pendings'] as const,
};

/**
 * 요청을 보내고 봉투를 푼다. allowNullData 면 성공 응답의 data:null(내 리뷰 없음·삭제 성공)을
 * null 로 돌려주고, 아니면 실패로 본다.
 */
async function request<T>(
  path: string,
  init: RequestInit,
  fallbackMessage: string,
  allowNullData = false,
): Promise<T | null> {
  let response: Response;
  try {
    response = await authenticatedFetch(path, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init.body ? { 'Content-Type': 'application/json' } : {}),
      },
    });
  } catch (error) {
    rethrowSessionFailure(error);
    throw new ApartmentReviewApiError('NETWORK_ERROR', '네트워크 연결을 확인해 주세요.');
  }

  const body = (await response.json().catch(() => null)) as ApiEnvelope<T> | null;

  if (!response.ok || !body?.success || (body.data === null && !allowNullData)) {
    throw new ApartmentReviewApiError(body?.code ?? 'UNKNOWN', body?.message ?? fallbackMessage);
  }

  return body.data ?? null;
}

function withExperience(
  params: URLSearchParams,
  experienceType: ApartmentReviewExperienceType | null,
): URLSearchParams {
  if (experienceType !== null) params.set('experienceType', experienceType);
  return params;
}

export async function getApartmentReviewSummary(
  apartmentId: number,
  experienceType: ApartmentReviewExperienceType | null,
): Promise<ApartmentReviewSummary> {
  const query = withExperience(new URLSearchParams(), experienceType).toString();
  const data = await request<ApartmentReviewSummary>(
    `/api/v1/apartments/${apartmentId}/reviews/summary${query ? `?${query}` : ''}`,
    { method: 'GET' },
    '리뷰 요약을 불러오지 못했어요.',
  );
  return data as ApartmentReviewSummary;
}

export async function getApartmentReviews(
  apartmentId: number,
  experienceType: ApartmentReviewExperienceType | null,
  cursor: number | null,
): Promise<ApartmentReviewPage> {
  const params = withExperience(
    new URLSearchParams({ size: String(APARTMENT_REVIEW_PAGE_SIZE) }),
    experienceType,
  );
  if (cursor !== null) params.set('cursor', String(cursor));
  const data = await request<ApartmentReviewPage>(
    `/api/v1/apartments/${apartmentId}/reviews?${params.toString()}`,
    { method: 'GET' },
    '리뷰를 불러오지 못했어요.',
  );
  return data as ApartmentReviewPage;
}

/** 내 리뷰. 아직 안 썼으면 null. */
export function getMyApartmentReview(apartmentId: number): Promise<MyApartmentReview | null> {
  return request<MyApartmentReview>(
    `/api/v1/apartments/${apartmentId}/reviews/me`,
    { method: 'GET' },
    '내 리뷰를 불러오지 못했어요.',
    true,
  );
}

/** 없으면 만들고 있으면 고친다. 같은 단지의 리뷰 작성 대기도 서버가 완료 처리한다. */
export async function upsertMyApartmentReview(
  apartmentId: number,
  body: ApartmentReviewUpsertRequest,
): Promise<MyApartmentReview> {
  const data = await request<MyApartmentReview>(
    `/api/v1/apartments/${apartmentId}/reviews/me`,
    { method: 'PUT', body: JSON.stringify(body) },
    '리뷰를 저장하지 못했어요.',
  );
  return data as MyApartmentReview;
}

export async function deleteMyApartmentReview(apartmentId: number): Promise<void> {
  await request<null>(
    `/api/v1/apartments/${apartmentId}/reviews/me`,
    { method: 'DELETE' },
    '리뷰를 지우지 못했어요.',
    true,
  );
}

export async function getApartmentReviewPendings(): Promise<ApartmentReviewPending[]> {
  const data = await request<{ items: ApartmentReviewPending[] }>(
    '/api/v1/members/me/apartment-review-pendings',
    { method: 'GET' },
    '리뷰 작성 대기 목록을 불러오지 못했어요.',
  );
  return data?.items ?? [];
}
