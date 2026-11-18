import { locationConsent } from '@/features/locationConsent/service';
import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';
import { useAuthStore } from '@/store/authStore';

import type { ChatbotLocation } from '../chatbotLocation';
import { parseChatbotResponse } from './parseChatbotResponse';
import { ChatbotApiError, type SendChatbotMessageResult } from './types';

/**
 * 대화에 질문을 전송한다(202 Accepted). content는 서버가 trim 후 1~1000자로 재검증한다.
 * 반환된 assistantMessage.messageId를 로딩 버블로 두고, polling 정보로 이력을 폴링한다.
 * 답변 생성 중 재전송 시 409 CHATBOT_RESPONSE_IN_PROGRESS가 난다.
 *
 * location은 사용자가 "내 위치 기준"을 고른 질문에만 붙인다(FE-001). 서버는 근거 계약 v2 요청
 * `location`을 받아 검증하고(잘못된 위치는 질문을 막지 않고 무시), 장소 검색 연결(BE-002) 전까지는
 * 답변에 쓰지 않는다.
 */
export async function sendChatbotMessage(
  apartmentId: number,
  conversationId: number,
  content: string,
  location: ChatbotLocation | null = null,
): Promise<SendChatbotMessageResult> {
  const { accessToken, sessionVersion } = useAuthStore.getState();

  let response: Response;
  try {
    response = await authenticatedFetch(
      `/api/v1/apartments/${apartmentId}/chatbot/conversations/${conversationId}/messages`,
      () => {
        const permittedLocation = locationConsent.allowed() ? location : null;
        return {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(
            permittedLocation === null ? { content } : { content, location: permittedLocation },
          ),
        };
      },
      {
        expectedSessionVersion: sessionVersion,
        fallbackAccessToken: accessToken ?? undefined,
      },
    );
  } catch (error) {
    rethrowSessionFailure(error);
    throw new ChatbotApiError('NETWORK_ERROR', '네트워크 연결을 확인해주세요.');
  }

  return parseChatbotResponse<SendChatbotMessageResult>(response, '질문을 전송하지 못했습니다.');
}
