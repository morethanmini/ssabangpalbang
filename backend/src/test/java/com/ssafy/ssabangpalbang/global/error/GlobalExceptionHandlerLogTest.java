package com.ssafy.ssabangpalbang.global.error;

import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.JpaSystemException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerLogTest {

    // 가짜 값이다. 실제 개인정보가 아니다.
    private static final String VIOLATED_VALUE = "user@example.test";

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void unexpectedDataAccessExceptionLogsTypeAndSqlStateOnly(CapturedOutput output) {
        DataIntegrityViolationException exception = uniqueEmailViolation();

        ResponseEntity<ApiResponse<Object>> response =
                handler.handleUnexpectedException(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code())
                .isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR.getCode());
        String logs = output.getOut() + output.getErr();
        assertThat(logs)
                .contains("DataIntegrityViolationException")
                .contains("sqlState=23505")
                .doesNotContain(VIOLATED_VALUE)
                .doesNotContain("Key (email)");
    }

    @Test
    void unexpectedExceptionWrappingSqlExceptionLogsTypeAndSqlStateOnly(CapturedOutput output) {
        JpaSystemException exception = new JpaSystemException(new RuntimeException(
                "flush failed",
                sqlException()
        ));

        handler.handleUnexpectedException(exception);

        String logs = output.getOut() + output.getErr();
        assertThat(logs)
                .contains("JpaSystemException")
                .contains("sqlState=23505")
                .doesNotContain(VIOLATED_VALUE);
    }

    @Test
    void unexpectedNonDatabaseExceptionKeepsStackTrace(CapturedOutput output) {
        handler.handleUnexpectedException(new IllegalStateException("boom-marker"));

        String logs = output.getOut() + output.getErr();
        assertThat(logs)
                .contains("처리되지 않은 서버 오류가 발생했습니다.")
                .contains("IllegalStateException: boom-marker");
    }

    static DataIntegrityViolationException uniqueEmailViolation() {
        return new DataIntegrityViolationException(
                "could not execute statement; Key (email)=(" + VIOLATED_VALUE + ") already exists.",
                sqlException()
        );
    }

    private static SQLException sqlException() {
        return new SQLException(
                "ERROR: duplicate key value violates unique constraint \"uq_member_email\"\n"
                        + "  Detail: Key (email)=(" + VIOLATED_VALUE + ") already exists.",
                "23505"
        );
    }
}
