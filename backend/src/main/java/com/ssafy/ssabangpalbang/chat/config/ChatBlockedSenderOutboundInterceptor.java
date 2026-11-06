package com.ssafy.ssabangpalbang.chat.config;

import com.ssafy.ssabangpalbang.chat.event.ChatMessageBroadcastListener;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * 클라이언트로 나가는 채팅 프레임에서 개인 차단 정책을 적용한다(BE-035).
 *
 * <p>{@link ChatMessageBroadcastListener}가 공용 토픽 메시지에 "발신자를 차단한 회원 id" 집합을
 * 서버 내부 헤더로 붙인다. simple broker가 구독 세션마다 복제한 MESSAGE가 이 채널을 지날 때
 * 세션 회원이 그 집합에 있으면 프레임을 보내지 않는다. 판정은 메시지마다 하므로 차단·해제 직후,
 * 이미 연결된 세션과 재접속한 세션 모두 같은 정책을 받는다. 내부 헤더는 항상 제거해 클라이언트와
 * 다른 구독자에게 차단 관계가 드러나지 않게 한다.</p>
 *
 * <p>세션 회원을 알 수 없으면(등록 전 등) 기존처럼 전달한다. 클라이언트의 {@code senderId} 숨김이
 * 2차 방어다. 내부 헤더가 없는 메시지(SYSTEM·오류 큐 등)는 건드리지 않는다.</p>
 */
@Component
@RequiredArgsConstructor
public class ChatBlockedSenderOutboundInterceptor implements ChannelInterceptor {

    private final ChatSessionMemberRegistry sessionMemberRegistry;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        Object hiddenFrom = message.getHeaders().get(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER);
        if (hiddenFrom == null) {
            return message;
        }
        if (hiddenFrom instanceof Collection<?> memberIds && !memberIds.isEmpty()) {
            String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
            boolean hidden = sessionMemberRegistry.findMemberId(sessionId)
                    .map(memberIds::contains)
                    .orElse(false);
            if (hidden) {
                return null;
            }
        }
        return withoutInternalHeader(message);
    }

    private Message<?> withoutInternalHeader(Message<?> message) {
        MessageHeaderAccessor accessor = MessageHeaderAccessor.getMutableAccessor(message);
        accessor.removeHeader(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER);
        return MessageBuilder.createMessage(message.getPayload(), accessor.getMessageHeaders());
    }
}
