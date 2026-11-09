package com.ssafy.ssabangpalbang.chatbot.integration;

/**
 * 질문 저장 트랜잭션이 커밋된 뒤 답변 생성을 시작하라는 신호다.
 *
 * <p>엔티티가 아니라 ID만 담는다. 워커는 별도 트랜잭션에서 다시 조회한다 —
 * 동기 트랜잭션의 영속성 컨텍스트가 이미 닫혀 있다.
 *
 * <p>{@code currentLocation}은 사용자가 「내 위치 기준」으로 물은 장소 질문에만 있다(BE-002).
 * 이벤트는 메모리로만 전달되고 DB·로그·AI에 좌표를 남기지 않는다. 유실 복구로 다시 만든 이벤트에는 없다
 * (그때는 단지 중심 기준으로 검색하고 그렇게 표시한다).
 */
public record ChatbotAnswerRequestedEvent(
        Long conversationId,
        Long assistantMessageId,
        Long apartmentId,
        String apartmentName,
        String question,
        SearchPoint currentLocation
) {

    public ChatbotAnswerRequestedEvent(
            Long conversationId,
            Long assistantMessageId,
            Long apartmentId,
            String apartmentName,
            String question
    ) {
        this(conversationId, assistantMessageId, apartmentId, apartmentName, question, null);
    }

    /** 장소 검색 기준 좌표다. 로그·예외 메시지에 남지 않도록 {@code toString}을 가린다. */
    public record SearchPoint(double latitude, double longitude) {

        @Override
        public String toString() {
            return "SearchPoint[redacted]";
        }
    }
}
