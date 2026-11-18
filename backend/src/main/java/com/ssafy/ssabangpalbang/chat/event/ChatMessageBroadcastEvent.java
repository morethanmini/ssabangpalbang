package com.ssafy.ssabangpalbang.chat.event;

import com.ssafy.ssabangpalbang.chat.dto.ChatMessageBroadcastResponse;

import java.util.Set;

/**
 * 채팅 메시지 저장 트랜잭션이 커밋된 뒤에만 처리해야 하는 실시간 발행 이벤트다.
 * payload는 이미 완성된 응답이므로 Listener는 추가 DB 조회 없이 그대로 발행한다.
 *
 * <p>BE-035: {@code hiddenFromMemberIds}는 발신자를 개인 차단한 회원 id다. 저장 트랜잭션 안에서
 * 계산해 담고, 이 회원들의 STOMP 세션에는 해당 프레임을 보내지 않는다. SYSTEM 메시지는 빈 집합이다.</p>
 */
public record ChatMessageBroadcastEvent(
        ChatMessageBroadcastResponse payload,
        Set<Long> hiddenFromMemberIds
) {

    public ChatMessageBroadcastEvent {
        hiddenFromMemberIds = hiddenFromMemberIds == null ? Set.of() : Set.copyOf(hiddenFromMemberIds);
    }

    public ChatMessageBroadcastEvent(ChatMessageBroadcastResponse payload) {
        this(payload, Set.of());
    }
}
