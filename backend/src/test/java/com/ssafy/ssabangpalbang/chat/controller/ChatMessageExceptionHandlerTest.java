package com.ssafy.ssabangpalbang.chat.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.chat.dto.ChatErrorPayload;
import com.ssafy.ssabangpalbang.chat.service.ChatSendRejectedException;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ChatMessageExceptionHandlerTest {

    private final ChatMessageExceptionHandler handler = new ChatMessageExceptionHandler();

    @Test
    void BusinessException은_errorCode와_message를_그대로_담아_반환한다() {
        ChatErrorPayload payload = handler.handleBusinessException(
                new BusinessException(ErrorCode.CHAT_CONTENT_REQUIRED)
        );

        assertThat(payload).isEqualTo(new ChatErrorPayload(
                ErrorCode.CHAT_CONTENT_REQUIRED.getCode(),
                ErrorCode.CHAT_CONTENT_REQUIRED.getMessage()
        ));
    }

    @Test
    void 막힌_전송은_사유_문구와_전송_ID를_준다() {
        BusinessException cause = new BusinessException(
                ErrorCode.CONTENT_MODERATION_BLOCKED,
                "올릴 수 없는 내용이 있어요(주민등록번호처럼 보이는 숫자). 고친 뒤 다시 올려 주세요.",
                Map.of("reasons", List.of("RESIDENT_NUMBER"))
        );

        ChatErrorPayload payload = handler.handleSendRejected(new ChatSendRejectedException(cause, "client-1"));

        assertThat(payload).isEqualTo(new ChatErrorPayload(
                "CONTENT_MODERATION_BLOCKED",
                "올릴 수 없는 내용이 있어요(주민등록번호처럼 보이는 숫자). 고친 뒤 다시 올려 주세요.",
                "client-1",
                Map.of("reasons", List.of("RESIDENT_NUMBER"))
        ));
    }

    @Test
    void 소통_제한으로_막힌_전송은_제한_종료_시각을_data로_준다() {
        Instant until = Instant.parse("2026-11-13T01:00:00Z");
        BusinessException cause = new BusinessException(
                ErrorCode.COMMUNICATION_RESTRICTED,
                Map.of("restrictedUntil", until)
        );

        ChatErrorPayload payload = handler.handleSendRejected(new ChatSendRejectedException(cause, "client-2"));

        assertThat(payload.code()).isEqualTo("COMMUNICATION_RESTRICTED");
        assertThat(payload.clientMessageId()).isEqualTo("client-2");
        assertThat(payload.data()).containsEntry("restrictedUntil", until);
    }

    @Test
    void 전송_ID가_없는_오류는_그_필드를_내보내지_않는다() throws Exception {
        ChatErrorPayload payload = handler.handleBusinessException(
                new BusinessException(ErrorCode.CHAT_CONTENT_REQUIRED)
        );

        assertThat(new ObjectMapper().writeValueAsString(payload)).doesNotContain("clientMessageId");
    }

    @Test
    void 예상하지_못한_예외는_INTERNAL_SERVER_ERROR로_변환한다() {
        ChatErrorPayload payload = handler.handleUnexpected(new IllegalStateException("boom"));

        assertThat(payload).isEqualTo(new ChatErrorPayload(
                ErrorCode.INTERNAL_SERVER_ERROR.getCode(),
                ErrorCode.INTERNAL_SERVER_ERROR.getMessage()
        ));
    }
}
