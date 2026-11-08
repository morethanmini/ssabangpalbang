package com.ssafy.ssabangpalbang.chat.event;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;

/**
 * 채팅 메시지 저장 트랜잭션이 AFTER_COMMIT된 뒤에만 실시간 발행을 수행한다.
 *
 * <p>payload는 트랜잭션 안에서 이미 완성되었으므로 여기서는 DB 조회나
 * Lazy Loading 없이 {@link SimpMessagingTemplate#convertAndSend}만 호출한다.</p>
 *
 * <p>BE-035: 발신자를 차단한 회원 id가 있으면 STOMP 프레임에 실리지 않는 서버 내부 헤더
 * ({@link #HIDDEN_FROM_MEMBER_IDS_HEADER}, native 헤더 아님)로 함께 보낸다.
 * {@code ChatBlockedSenderOutboundInterceptor}가 세션별로 이 헤더를 읽고 지운다.</p>
 */
@Component
@RequiredArgsConstructor
public class ChatMessageBroadcastListener {

    /** 서버 내부 전용 메시지 헤더 이름. 클라이언트로 나가기 전에 항상 제거된다. */
    public static final String HIDDEN_FROM_MEMBER_IDS_HEADER = "chatHiddenFromMemberIds";

    private static final Logger log = LoggerFactory.getLogger(ChatMessageBroadcastListener.class);

    private static final String DESTINATION_TEMPLATE = "/sub/studies/%d/chat";

    private final SimpMessagingTemplate messagingTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onChatMessageBroadcast(ChatMessageBroadcastEvent event) {
        String destination = DESTINATION_TEMPLATE.formatted(event.payload().studyId());
        try {
            if (event.hiddenFromMemberIds().isEmpty()) {
                messagingTemplate.convertAndSend(destination, event.payload());
            } else {
                messagingTemplate.convertAndSend(
                        destination,
                        event.payload(),
                        hiddenFromHeaders(event.hiddenFromMemberIds())
                );
            }
            log.info(
                    "event=chat_message_broadcast messageId={} studyId={} destination={} messageType={}",
                    event.payload().messageId(),
                    event.payload().studyId(),
                    destination,
                    event.payload().messageType()
            );
        } catch (RuntimeException exception) {
            log.warn(
                    "event=chat_message_broadcast_failed messageId={} studyId={} destination={} exceptionClass={}",
                    event.payload().messageId(),
                    event.payload().studyId(),
                    destination,
                    exception.getClass().getName(),
                    exception
            );
            throw exception;
        }
    }

    /**
     * native 헤더가 아닌 메시지 헤더로만 싣는다. Map을 그대로 넘기면 SimpMessagingTemplate이
     * native 헤더로 바꿔 STOMP 프레임에 노출하므로, 변경 가능한 accessor의 헤더를 넘긴다.
     */
    private MessageHeaders hiddenFromHeaders(Set<Long> hiddenFromMemberIds) {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setHeader(HIDDEN_FROM_MEMBER_IDS_HEADER, Set.copyOf(hiddenFromMemberIds));
        accessor.setLeaveMutable(true);
        return accessor.getMessageHeaders();
    }
}
