package com.ssafy.ssabangpalbang.chatbot.client;

/**
 * AI 답변 호출의 기술적 실패다. 202를 이미 보낸 뒤이므로 HTTP로 알릴 수 없고,
 * 워커가 메시지를 FAILED로 저장하는 신호로만 쓴다.
 */
public class ChatbotAiException extends RuntimeException {

    /** FastAPI가 기능 비활성으로 거절한 응답 코드다. 설정을 바꾸기 전에는 재시도해도 같다. */
    public static final String RAG_DISABLED = "RAG_DISABLED";
    /** AI 서버가 웹 검색 시간 초과·장애로 근거를 확인하지 못했다(BE-001 5단계). 근거 없음과 다르다. */
    public static final String WEB_SEARCH_TIMEOUT = "WEB_SEARCH_TIMEOUT";
    public static final String WEB_SEARCH_UNAVAILABLE = "WEB_SEARCH_UNAVAILABLE";

    private final boolean retryable;
    private final String errorCode;

    public ChatbotAiException(String message) {
        this(message, null, false);
    }

    public ChatbotAiException(String message, Throwable cause) {
        this(message, cause, false);
    }

    public ChatbotAiException(
            String message,
            Throwable cause,
            boolean retryable
    ) {
        this(message, cause, retryable, null);
    }

    public ChatbotAiException(
            String message,
            Throwable cause,
            boolean retryable,
            String errorCode
    ) {
        super(message, cause);
        this.retryable = retryable;
        this.errorCode = errorCode;
    }

    public boolean isRetryable() {
        return retryable;
    }

    /** FastAPI {@code detail.code}. 응답에 코드가 없거나 형식이 다르면 null이다. */
    public String getErrorCode() {
        return errorCode;
    }

    /** 웹 검색을 끝내지 못해 근거가 있는지조차 모르는 실패다. 다시 질문하면 될 수 있다. */
    public boolean isWebSearchFailure() {
        return WEB_SEARCH_TIMEOUT.equals(errorCode) || WEB_SEARCH_UNAVAILABLE.equals(errorCode);
    }

    public boolean isDisabled() {
        return RAG_DISABLED.equals(errorCode);
    }
}
