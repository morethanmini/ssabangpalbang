package com.ssafy.ssabangpalbang.chatbot.dto;

import java.util.Objects;

/**
 * 「내 위치 기준」 장소 질문의 검색 원점이다(BE-002). 검증을 통과한 요청 {@code location}에서만 만든다.
 *
 * <p>메모리로만 전달하고 DB·로그·AI에 남기지 않는다. 카카오로 보낼 때는 격자 중심으로 바꾼 값만 보낸다
 * ({@code ChatbotPlaceAnswerService}). {@code memberId}는 실제로 좌표를 쓴 시점에 위치 이용 원장을 남기는 데 쓴다.
 * 로그·예외 메시지에 좌표가 남지 않도록 {@code toString}을 가린다.
 */
public record PlaceSearchOrigin(Long memberId, double latitude, double longitude) {

    public PlaceSearchOrigin {
        Objects.requireNonNull(memberId, "memberId");
    }

    @Override
    public String toString() {
        return "PlaceSearchOrigin[redacted]";
    }
}
