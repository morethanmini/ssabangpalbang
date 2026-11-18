package com.ssafy.ssabangpalbang.chat.event;

import com.ssafy.ssabangpalbang.chat.dto.ChatMessageBroadcastResponse;
import com.ssafy.ssabangpalbang.chat.dto.ChatSenderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ChatMessageBroadcastListenerTest {

    private static final Long STUDY_ID = 7L;
    private static final Long MESSAGE_ID = 1080L;
    private static final String DESTINATION = "/sub/studies/7/chat";

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private ChatMessageBroadcastListener listener;

    @BeforeEach
    void setUp() {
        listener = new ChatMessageBroadcastListener(messagingTemplate);
    }

    @Test
    void AFTER_COMMIT_발행은_destination으로_한_번_convertAndSend한다() {
        ChatMessageBroadcastEvent event = event();

        listener.onChatMessageBroadcast(event);

        verify(messagingTemplate, times(1)).convertAndSend(eq(DESTINATION), eq(event.payload()));
    }

    @Test
    void convertAndSend_실패는_예외를_삼키지_않는다() {
        ChatMessageBroadcastEvent event = event();
        doThrow(new IllegalStateException("broker down"))
                .when(messagingTemplate)
                .convertAndSend(eq(DESTINATION), eq(event.payload()));

        assertThatThrownBy(() -> listener.onChatMessageBroadcast(event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("broker down");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 발신자를_차단한_회원이_있으면_native가_아닌_내부_헤더로_함께_보낸다() {
        ChatMessageBroadcastEvent event = new ChatMessageBroadcastEvent(event().payload(), Set.of(8L));

        listener.onChatMessageBroadcast(event);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(messagingTemplate).convertAndSend(eq(DESTINATION), eq(event.payload()), captor.capture());
        MessageHeaders sent = (MessageHeaders) captor.getValue();
        assertThat(sent.get(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER)).isEqualTo(Set.of(8L));
        // native 헤더로 넣으면 STOMP 프레임에 노출되므로 native 헤더에는 없어야 한다.
        assertThat(SimpMessageHeaderAccessor.getFirstNativeHeader(
                ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER, sent
        )).isNull();
    }

    private ChatMessageBroadcastEvent event() {
        return new ChatMessageBroadcastEvent(new ChatMessageBroadcastResponse(
                MESSAGE_ID,
                STUDY_ID,
                "TEXT",
                "본문은 로그에 남기지 않음",
                null,
                new ChatSenderResponse(42L, "루돌푸", "PALBANG"),
                OffsetDateTime.of(2026, 8, 6, 10, 0, 0, 0, ZoneOffset.ofHours(9)),
                false,
                null
        ));
    }
}
