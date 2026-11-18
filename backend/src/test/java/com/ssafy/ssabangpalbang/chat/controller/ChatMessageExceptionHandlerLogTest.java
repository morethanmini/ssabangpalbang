package com.ssafy.ssabangpalbang.chat.controller;

import com.ssafy.ssabangpalbang.chat.dto.ChatErrorPayload;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class ChatMessageExceptionHandlerLogTest {

    // 가짜 값이다. 실제 개인정보가 아니다.
    private static final String VIOLATED_VALUE = "user@example.test";

    private final ChatMessageExceptionHandler handler = new ChatMessageExceptionHandler();

    @Test
    void unexpectedDataAccessExceptionLogsTypeAndSqlStateOnly(CapturedOutput output) {
        DataIntegrityViolationException exception = new DataIntegrityViolationException(
                "could not execute statement; Key (email)=(" + VIOLATED_VALUE + ") already exists.",
                new SQLException(
                        "Detail: Key (email)=(" + VIOLATED_VALUE + ") already exists.",
                        "23505"
                )
        );

        ChatErrorPayload payload = handler.handleUnexpected(exception);

        assertThat(payload).isEqualTo(new ChatErrorPayload(
                ErrorCode.INTERNAL_SERVER_ERROR.getCode(),
                ErrorCode.INTERNAL_SERVER_ERROR.getMessage()
        ));
        String logs = output.getOut() + output.getErr();
        assertThat(logs)
                .contains("DataIntegrityViolationException")
                .contains("sqlState=23505")
                .doesNotContain(VIOLATED_VALUE)
                .doesNotContain("Key (email)");
    }
}
