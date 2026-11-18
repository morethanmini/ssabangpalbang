import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import { type ApiEnvelope, type CancelStudyResult, StudyApiError } from './types';

const NETWORK_ERROR_MESSAGE = '네트워크 연결을 확인해 주세요.';
const FALLBACK_ERROR_MESSAGE = '스터디를 삭제하지 못했습니다.';

/**
 * DELETE /studies/{studyId} — 스터디장만, 모집 중·모집 마감 상태에서만 가능(docs/API.md "스터디 취소").
 * 서버는 데이터를 지우지 않고 CANCELED 상태로 바꿉니다. 화면에서는 "삭제"로 부릅니다.
 */
export async function cancelStudy(
  studyId: number,
  accessToken?: string,
  sessionVersion?: number,
): Promise<CancelStudyResult> {
  let response: Response;
  try {
    response = await authenticatedFetch(
      `/api/v1/studies/${studyId}`,
      { method: 'DELETE' },
      { fallbackAccessToken: accessToken, expectedSessionVersion: sessionVersion },
    );
  } catch (error) {
    rethrowSessionFailure(error);
    throw new StudyApiError('COMMON_NETWORK_ERROR', NETWORK_ERROR_MESSAGE);
  }

  const body = (await response.json().catch(() => null)) as ApiEnvelope<CancelStudyResult> | null;

  if (!response.ok || !body?.success || body.data === null || body.data === undefined) {
    throw new StudyApiError(body?.code ?? 'UNKNOWN', body?.message?.trim() || FALLBACK_ERROR_MESSAGE);
  }

  return body.data;
}
