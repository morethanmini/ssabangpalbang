package com.ssafy.ssabangpalbang.apartment.dataload.client;

import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Set;

/**
 * 공공데이터·카카오 API 장애를 "데이터 없음"과 구분해 알리는 예외다.
 *
 * <p>{@link RestClientException#getMessage()}에는 요청 URL(공공데이터 serviceKey 포함)이 들어갈 수
 * 있으므로 원본 예외를 cause로 붙이지 않고, 메시지에도 넣지 않는다. 남기는 정보는 오류 코드,
 * HTTP 상태, 원본 예외 클래스 이름뿐이다(Spring Batch는 실패 예외의 스택을 로그·메타에 남긴다).
 */
public class ExternalApiException extends RuntimeException {

    // 공공데이터포털 공통 결과코드 중 일시 장애로 보는 값: APPLICATION_ERROR, DB_ERROR, HTTP_ERROR, SERVICETIMEOUT_ERROR
    private static final Set<String> RETRYABLE_RESULT_CODES = Set.of("01", "02", "04", "05");

    private final ErrorCode errorCode;
    private final Integer httpStatus;
    private final boolean retryable;

    public ExternalApiException(ErrorCode errorCode, Integer httpStatus, boolean retryable, String safeMessage) {
        super(safeMessage, null, false, true);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.retryable = retryable;
    }

    public static ExternalApiException from(ErrorCode errorCode, String apiName, RestClientException exception) {
        if (exception instanceof RestClientResponseException responseException) {
            int status = responseException.getStatusCode().value();
            boolean retryable = status >= 500 || status == 429;
            return new ExternalApiException(
                    errorCode, status, retryable,
                    "%s 호출 실패(status=%d, exception=%s)".formatted(
                            apiName, status, exception.getClass().getSimpleName()
                    )
            );
        }
        boolean retryable = exception instanceof ResourceAccessException;
        return new ExternalApiException(
                errorCode, null, retryable,
                "%s 호출 실패(exception=%s%s)".formatted(
                        apiName, exception.getClass().getSimpleName(), rootCauseSuffix(exception)
                )
        );
    }

    public static ExternalApiException resultCode(ErrorCode errorCode, String apiName, String resultCode) {
        String safeCode = resultCode != null && resultCode.matches("[0-9A-Za-z_]{1,10}") ? resultCode : "?";
        return new ExternalApiException(
                errorCode, null, RETRYABLE_RESULT_CODES.contains(safeCode),
                "%s 오류 응답(resultCode=%s)".formatted(apiName, safeCode)
        );
    }

    public static ExternalApiException invalidResponse(ErrorCode errorCode, String apiName, String reason) {
        return new ExternalApiException(
                errorCode, null, false,
                "%s 응답 해석 실패(%s)".formatted(apiName, reason)
        );
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    public boolean isRetryable() {
        return retryable;
    }

    private static String rootCauseSuffix(Throwable exception) {
        Throwable root = exception;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root == exception ? "" : ", cause=" + root.getClass().getSimpleName();
    }

    /** 작업 원장 {@code last_error_code}에 그대로 기록하는 값이다. */
    public enum ErrorCode {
        LIST_FETCH_FAILED,
        EXTERNAL_API_FAILED
    }
}
