import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import { ReportPublicationFlowError } from './reportPublicationFlow';

/**
 * BE-010 공개 문장 가리기 API(S15P31F104-32). 스터디장만 쓸 수 있고 서버가 권한을 판정한다.
 * docs/API.md "공개 문장 가리기 (BE-010)". 문장 고치기(REPLACE)는 정책 미정이라 보내지 않는다.
 */

interface ApiEnvelope {
  success: boolean;
  code: string;
}

async function send(path: string, init: RequestInit): Promise<void> {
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
  const body = (await response.json().catch(() => null)) as ApiEnvelope | null;
  if (!response.ok || !body?.success) {
    throw new ReportPublicationFlowError(body?.code ?? 'UNKNOWN');
  }
}

const textOverrides = (reportId: number) =>
  `/api/v1/reports/${reportId}/publication/text-overrides`;

/** 위험 문장을 공개본에서 '[비공개 처리됨]'으로 가린다. 원본 리포트는 바뀌지 않는다. */
export function hidePublicationText(reportId: number, fieldKey: string): Promise<void> {
  return send(textOverrides(reportId), {
    method: 'PUT',
    body: JSON.stringify({ fieldKey, action: 'HIDE' }),
  });
}

/** 가림을 되돌린다. 없어도 성공한다. */
export function unhidePublicationText(reportId: number, fieldKey: string): Promise<void> {
  return send(`${textOverrides(reportId)}?fieldKey=${encodeURIComponent(fieldKey)}`, {
    method: 'DELETE',
  });
}
