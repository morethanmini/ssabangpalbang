package com.ssafy.ssabangpalbang.chat.config;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.chat.event.ChatMessageBroadcastListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ChatBlockedSenderOutboundInterceptorTest {

    private static final String HEADER = ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER;
    private static final Long BLOCKER_ID = 20L;
    private static final Long OTHER_ID = 30L;

    private final MessageChannel channel = mock(MessageChannel.class);
    private ChatSessionMemberRegistry registry;
    private ChatBlockedSenderOutboundInterceptor interceptor;

    @BeforeEach
    void setUp() {
        registry = new ChatSessionMemberRegistry();
        interceptor = new ChatBlockedSenderOutboundInterceptor(registry);
        connect("blocker-session", BLOCKER_ID);
        connect("other-session", OTHER_ID);
    }

    @Test
    void 발신자를_차단한_회원의_세션으로_가는_프레임은_버린다() {
        Message<?> result = interceptor.preSend(outbound("blocker-session", Set.of(BLOCKER_ID)), channel);

        assertThat(result).isNull();
    }

    @Test
    void 차단하지_않은_회원의_세션에는_전달하고_내부_헤더를_지운다() {
        Message<?> result = interceptor.preSend(outbound("other-session", Set.of(BLOCKER_ID)), channel);

        assertThat(result).isNotNull();
        assertThat(result.getHeaders()).doesNotContainKey(HEADER);
        assertThat(SimpMessageHeaderAccessor.getSessionId(result.getHeaders())).isEqualTo("other-session");
        assertThat(new String((byte[]) result.getPayload(), StandardCharsets.UTF_8)).isEqualTo("{}");
    }

    @Test
    void 내부_헤더가_없는_메시지는_그대로_통과한다() {
        Message<byte[]> message = outbound("blocker-session", null);

        assertThat(interceptor.preSend(message, channel)).isSameAs(message);
    }

    @Test
    void 세션_회원을_모르면_기존처럼_전달하고_내부_헤더만_지운다() {
        Message<?> result = interceptor.preSend(outbound("unknown-session", Set.of(BLOCKER_ID)), channel);

        assertThat(result).isNotNull();
        assertThat(result.getHeaders()).doesNotContainKey(HEADER);
    }

    @Test
    void 빈_차단_집합이면_모두에게_전달한다() {
        Message<?> result = interceptor.preSend(outbound("blocker-session", Set.of()), channel);

        assertThat(result).isNotNull();
        assertThat(result.getHeaders()).doesNotContainKey(HEADER);
    }

    @Test
    void 연결이_끊긴_세션은_등록부에서_지워지고_재접속한_새_세션에_같은_정책이_적용된다() {
        registry.onDisconnect(new SessionDisconnectEvent(
                this, MessageBuilder.withPayload(new byte[0]).build(), "blocker-session", CloseStatus.NORMAL
        ));
        assertThat(registry.findMemberId("blocker-session")).isEmpty();

        connect("blocker-session-2", BLOCKER_ID);

        assertThat(interceptor.preSend(outbound("blocker-session-2", Set.of(BLOCKER_ID)), channel)).isNull();
    }

    @Test
    void 인증_주체가_회원이_아니면_등록하지_않는다() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECTED);
        accessor.setSessionId("anonymous-session");
        Message<byte[]> connected = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        registry.onConnected(new SessionConnectedEvent(this, connected, () -> "anonymous"));

        assertThat(registry.findMemberId("anonymous-session")).isEmpty();
        assertThat(registry.findMemberId(null)).isEmpty();
    }

    private void connect(String sessionId, Long memberId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECTED);
        accessor.setSessionId(sessionId);
        Message<byte[]> connected = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        registry.onConnected(new SessionConnectedEvent(
                this,
                connected,
                UsernamePasswordAuthenticationToken.authenticated(new AuthenticatedMember(memberId), null, List.of())
        ));
    }

    private Message<byte[]> outbound(String sessionId, Set<Long> hiddenFrom) {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        accessor.setSessionId(sessionId);
        accessor.setSubscriptionId("sub-0");
        accessor.setDestination("/sub/studies/7/chat");
        if (hiddenFrom != null) {
            accessor.setHeader(HEADER, hiddenFrom);
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage("{}".getBytes(StandardCharsets.UTF_8), accessor.getMessageHeaders());
    }
}
