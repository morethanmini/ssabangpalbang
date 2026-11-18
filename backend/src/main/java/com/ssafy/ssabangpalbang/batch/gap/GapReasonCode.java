package com.ssafy.ssabangpalbang.batch.gap;

/**
 * {@code ingest_gap.reason_code}(data_type = TRANSACTION). DB CHECK 없이 이 enum으로 관리한다.
 * 아파트 결손 사유는 {@link ApartmentGapReason}이다. {@code APARTMENT_NOT_REGISTERED}는 2026-10-20에 폐지했다.
 */
public enum GapReasonCode {

    /** 단지를 찾지 못함. K-apt 미등록 단지를 포함해 미매칭은 모두 이 값이다. */
    APARTMENT_NOT_FOUND,
    /** 후보가 여럿이고 단지명으로도 하나를 확정하지 못함. */
    AMBIGUOUS_MATCH,
    /**
     * 같은 법정동 단지명 부분일치 후보만 찾음(후보 1개여도). 저장하지 않고 관리자 확인을 기다린다(S15P31F104-226, match-v2).
     * 관리자가 확정하면 수동 규칙({@code MANUAL_RULE})으로 저장된다. {@code reason_detail} 앞에 후보 id가 있다.
     */
    REVIEW_REQUIRED,
    /** 필수 필드 누락·형식 오류. */
    INVALID_FIELD,
    /** 응답 항목을 해석하지 못함. */
    PARSE_ERROR
}
