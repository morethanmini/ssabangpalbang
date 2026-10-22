package com.ssafy.ssabangpalbang.batch.gap;

/**
 * {@code ingest_gap.reason_code}(data_type = APARTMENT). DB CHECK 없이 이 enum으로 관리한다.
 */
public enum ApartmentGapReason {

    INVALID_FIELD("단지목록 항목에 필수 값(kaptCode, 신규 단지의 kaptName)이 없습니다."),
    BASIC_INFO_NOT_FOUND("기본정보 API 응답에 단지가 없습니다."),
    GEOCODING_FAILED("도로명·지번 주소 모두로 좌표를 찾지 못했습니다.");

    private final String detail;

    ApartmentGapReason(String detail) {
        this.detail = detail;
    }

    public String detail() {
        return detail;
    }
}
