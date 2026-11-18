package com.ssafy.ssabangpalbang.fieldvisit.client;

/** 카카오 로컬 API의 설정·통신·응답 계약 실패를 route 서비스까지 전달한다. */
public class KakaoLocalPoiUnavailableException extends RuntimeException {

    /** 실패 원인 구분. 쿼터 초과는 HTTP 429만 인정한다(그 밖의 쿼터 표현은 공식 문서 확인 필요). */
    public enum Reason {
        QUOTA_EXCEEDED,
        UNAVAILABLE
    }

    private final Reason reason;

    public KakaoLocalPoiUnavailableException(String message) {
        this(message, Reason.UNAVAILABLE, null);
    }

    public KakaoLocalPoiUnavailableException(String message, Throwable cause) {
        this(message, Reason.UNAVAILABLE, cause);
    }

    public KakaoLocalPoiUnavailableException(String message, Reason reason, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
