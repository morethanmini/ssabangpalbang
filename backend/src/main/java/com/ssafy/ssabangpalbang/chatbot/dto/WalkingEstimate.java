package com.ssafy.ssabangpalbang.chatbot.dto;

/**
 * 도보 경로 기준 거리·시간이다. 장소 검색의 직선거리와 별개 값이며 서로 대체하지 않는다.
 * 경로를 얻지 못하면 거리·시간은 모두 0이고 상태만 ROUTE_UNAVAILABLE이다.
 */
public record WalkingEstimate(
        Status status,
        int distanceMeters,
        int durationSeconds,
        int displayMinutes
) {

    public enum Status {
        OK,
        ROUTE_UNAVAILABLE
    }

    public static WalkingEstimate ok(int distanceMeters, int durationSeconds) {
        return new WalkingEstimate(
                Status.OK, distanceMeters, durationSeconds, toDisplayMinutes(durationSeconds)
        );
    }

    public static WalkingEstimate unavailable() {
        return new WalkingEstimate(Status.ROUTE_UNAVAILABLE, 0, 0, 0);
    }

    /** 표시용 분은 초를 올림한다. 이 규칙은 여기서만 계산한다. */
    static int toDisplayMinutes(int durationSeconds) {
        return (durationSeconds + 59) / 60;
    }
}
