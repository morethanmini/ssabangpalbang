import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';
import { useAuthStore } from '@/store/authStore';

import { memberMessageErrorMessage, type MemberMessageErrorData } from '../memberMessageErrors';

export { MEMBER_MESSAGE_MAX_LENGTH } from '../memberMessageErrors';

export interface MemberMessageSendRequest {
  content: string;
  clientMessageId: string;
}

export interface MemberMessageSendResponse {
  recipientId: number;
  recipientNickname: string;
  notificationId: number;
  clientMessageId: string;
  sentAt: string;
}

export interface MemberMessageSendResult {
  code: string;
  message: string;
  data: MemberMessageSendResponse;
}

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | MemberMessageErrorData | null;
}

export class MemberMessageApiError extends Error {
  code: string;
  field?: string;

  constructor(code: string, message: string, field?: string) {
    super(message);
    this.name = 'MemberMessageApiError';
    this.code = code;
    this.field = field;
  }
}

function isErrorData(data: unknown): data is MemberMessageErrorData {
  return typeof data === 'object' && data !== null;
}

export async function sendMemberMessage(
  memberId: number,
  request: MemberMessageSendRequest,
): Promise<MemberMessageSendResult> {
  const { accessToken, sessionVersion } = useAuthStore.getState();

  let response: Response;
  try {
    response = await authenticatedFetch(
      `/api/v1/members/${memberId}/messages`,
      {
        method: 'POST',
        headers: {
          Accept: 'application/json',
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
      },
      {
        expectedSessionVersion: sessionVersion,
        fallbackAccessToken: accessToken ?? undefined,
      },
    );
  } catch (error) {
    rethrowSessionFailure(error);
    throw new MemberMessageApiError(
      'NETWORK_ERROR',
      '서버에 연결할 수 없어요. 네트워크 또는 서버 상태를 확인해 주세요.',
    );
  }

  const body = (await response
    .json()
    .catch(() => null)) as ApiEnvelope<MemberMessageSendResponse> | null;

  if (
    !response.ok ||
    !body?.success ||
    !body.data ||
    (isErrorData(body.data) && !('recipientId' in body.data))
  ) {
    const code = body?.code ?? 'UNKNOWN';
    const data = body?.data;
    throw new MemberMessageApiError(
      code,
      memberMessageErrorMessage(code, body?.message, data),
      isErrorData(data) && typeof data.field === 'string' ? data.field : undefined,
    );
  }

  return {
    code: body.code,
    message: body.message,
    data: body.data as MemberMessageSendResponse,
  };
}
