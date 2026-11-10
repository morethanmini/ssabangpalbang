import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import { textOverrideFailureCode, textOverrideRequest } from '../publicationText';
import { ReportPublicationFlowError } from './reportPublicationFlow';

/**
 * BE-010 공개 문장 가리기 API(S15P31F104-32). 스터디장만 쓸 수 있고 서버가 권한을 판정한다.
 * docs/API.md "공개 문장 가리기 (BE-010)". 요청 모양과 오류 코드 해석은 publicationText.ts(테스트 대상)에 있다.
 */
async function send(reportId: number, kind: 'hide' | 'unhide', fieldKey: string): Promise<void> {
  const { path, init } = textOverrideRequest(reportId, kind, fieldKey);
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
    throw new ReportPublicationFlowError('COMMON_NETWORK_ERROR');
  }
  const body: unknown = await response.json().catch(() => null);
  const failure = textOverrideFailureCode(response.ok, body);
  if (failure !== null) {
    throw new ReportPublicationFlowError(failure);
  }
}

/** 위험 문장을 공개본에서 '[비공개 처리됨]'으로 가린다. 원본 리포트는 바뀌지 않는다. */
export function hidePublicationText(reportId: number, fieldKey: string): Promise<void> {
  return send(reportId, 'hide', fieldKey);
}

/** 가림을 되돌린다. 없어도 성공한다. */
export function unhidePublicationText(reportId: number, fieldKey: string): Promise<void> {
  return send(reportId, 'unhide', fieldKey);
}
