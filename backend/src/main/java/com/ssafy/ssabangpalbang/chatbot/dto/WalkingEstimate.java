package com.ssafy.ssabangpalbang.chatbot.dto;

/**
 * 도보 경로 기준 거리·시간이다. 장소 검색의 직선거리와 별개 값이며 서로 대체하지 않는다.
 * 경로를 얻지 못하면 거리·시간은 모두 0이고 상태로 이유만 구분한다(직선거리로 시간을 추정하지 않는다).
 */
public record WalkingEstimate(
        Status status,
        int distanceMeters,
        int durationSeconds,
        int displayMinutes
) {

    public enum Status {
        /** 카카오 보행 경로로 거리·시간을 얻음 */
        OK,
        /** 카카오가 경로가 없다고 응답함(너무 멂·도로 없음·같은 지점 등) */
        NO_ROUTE,
        /** 카카오 쿼터 초과(429) 또는 챗봇 일일 호출 예산 소진 */
        QUOTA_EXCEEDED,
        /** 설정 없음·통신 실패·응답 계약 위반 */
        ROUTE_UNAVAILABLE
    }

    public static WalkingEstimate ok(int distanceMeters, int durationSeconds) {
        return new WalkingEstimate(
                Status.OK, distanceMeters, durationSeconds, toDisplayMinutes(durationSeconds)
        );
    }

    public static WalkingEstimate unavailable() {
        return failed(Status.ROUTE_UNAVAILABLE);
    }

    public static WalkingEstimate failed(Status status) {
        if (status == null || status == Status.OK) {
            throw new IllegalArgumentException("실패 상태가 아닙니다.");
        }
        return new WalkingEstimate(status, 0, 0, 0);
    }

    /** 표시용 분은 초를 올림한다. 이 규칙은 여기서만 계산한다. */
    static int toDisplayMinutes(int durationSeconds) {
        return (durationSeconds + 59) / 60;
    }
}
