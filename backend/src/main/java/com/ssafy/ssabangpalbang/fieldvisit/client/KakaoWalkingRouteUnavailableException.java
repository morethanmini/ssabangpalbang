package com.ssafy.ssabangpalbang.fieldvisit.client;

/** 카카오 보행 경로의 설정·통신·응답 계약 실패를 route 서비스까지 전달한다. */
public class KakaoWalkingRouteUnavailableException extends RuntimeException {

    /** 실패 원인 분류다. 좌표·키는 담지 않는다. */
    public enum Reason {
        /** 설정 없음·통신 실패·응답 계약 위반 등 일시적이거나 원인 불명인 실패 */
        UNAVAILABLE,
        /** 카카오가 경로를 찾지 못했다고 응답함(status가 OK가 아님) */
        NO_ROUTE,
        /** 쿼터 초과(HTTP 429) */
        QUOTA_EXCEEDED
    }

    private final Reason reason;

    public KakaoWalkingRouteUnavailableException(String message) {
        this(message, Reason.UNAVAILABLE);
    }

    public KakaoWalkingRouteUnavailableException(String message, Throwable cause) {
        this(message, Reason.UNAVAILABLE, cause);
    }

    public KakaoWalkingRouteUnavailableException(String message, Reason reason) {
        super(message);
        this.reason = reason == null ? Reason.UNAVAILABLE : reason;
    }

    public KakaoWalkingRouteUnavailableException(
            String message, Reason reason, Throwable cause
    ) {
        super(message, cause);
        this.reason = reason == null ? Reason.UNAVAILABLE : reason;
    }

    public Reason reason() {
        return reason;
    }
}
