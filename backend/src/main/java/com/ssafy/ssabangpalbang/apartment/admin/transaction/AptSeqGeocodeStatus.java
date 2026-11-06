package com.ssafy.ssabangpalbang.apartment.admin.transaction;

/**
 * {@code apt_seq_geocode.status}(V104). 응답 {@code status}는 여기에 캐시가 없을 때의 {@code NOT_GEOCODED}가 더해진다.
 */
public enum AptSeqGeocodeStatus {
    /** 대표 주소(지번 또는 도로명)의 카카오 결과 중 법정동코드가 같은 결과의 좌표를 채택했다. */
    GEOCODED,
    /** 지번·도로명 모두 법정동코드가 같은 결과가 없다(좌표 없음). */
    NOT_FOUND,
    /** 지번·도로명이 모두 없거나 법정동코드가 10자리가 아니다(호출 0). */
    NO_ADDRESS,
    /** 대표 법정동에 후보 단지가 없다(호출 0). 그 법정동에 단지가 생기면 다시 계산한다. */
    SKIPPED_NO_APARTMENT,
    /** 카카오 호출 실패(5xx·429·타임아웃·401 등). {@code error_code}에 코드·HTTP 상태만 둔다. */
    FAILED;

    /** 응답 전용: 캐시 행이 없다. */
    public static final String NOT_GEOCODED = "NOT_GEOCODED";
}
