package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

/** 관리자 실거래 API 응답 코드(S15P31F104-207). */
public enum AdminTransactionResponseCode implements ResponseCode {
    ADMIN_TRANSACTION_GAP_GROUPS_SUCCESS(
            "ADMIN_TRANSACTION_GAP_GROUPS_SUCCESS",
            "미매칭 실거래 묶음 조회에 성공했습니다."
    ),
    ADMIN_TRANSACTION_GAPS_SUCCESS(
            "ADMIN_TRANSACTION_GAPS_SUCCESS",
            "미매칭 실거래 목록 조회에 성공했습니다."
    ),
    ADMIN_TRANSACTION_SOURCES_SUCCESS(
            "ADMIN_TRANSACTION_SOURCES_SUCCESS",
            "실거래 원문 조회에 성공했습니다."
    ),
    ADMIN_MATCH_RULE_PREVIEW_SUCCESS(
            "ADMIN_MATCH_RULE_PREVIEW_SUCCESS",
            "수동 매칭 규칙 적용 결과를 미리 계산했습니다."
    ),
    ADMIN_MATCH_RULE_CREATE_SUCCESS(
            "ADMIN_MATCH_RULE_CREATE_SUCCESS",
            "수동 매칭 규칙을 적용했습니다."
    ),
    ADMIN_MATCH_RULE_ALREADY_EXISTS(
            "ADMIN_MATCH_RULE_ALREADY_EXISTS",
            "같은 수동 매칭 규칙이 이미 있어 그 규칙으로 다시 처리했습니다."
    ),
    ADMIN_MATCH_RULE_LIST_SUCCESS(
            "ADMIN_MATCH_RULE_LIST_SUCCESS",
            "수동 매칭 규칙 목록 조회에 성공했습니다."
    ),
    ADMIN_MATCH_RULE_DELETE_PREVIEW_SUCCESS(
            "ADMIN_MATCH_RULE_DELETE_PREVIEW_SUCCESS",
            "수동 매칭 규칙 삭제 영향을 계산했습니다."
    ),
    ADMIN_MATCH_RULE_DELETE_SUCCESS(
            "ADMIN_MATCH_RULE_DELETE_SUCCESS",
            "수동 매칭 규칙을 삭제했습니다."
    ),
    ADMIN_EXCLUSION_CREATE_SUCCESS(
            "ADMIN_EXCLUSION_CREATE_SUCCESS",
            "결손 제외 규칙을 만들었습니다."
    ),
    ADMIN_EXCLUSION_ALREADY_EXISTS(
            "ADMIN_EXCLUSION_ALREADY_EXISTS",
            "같은 대상의 결손 제외 규칙이 이미 있습니다."
    ),
    ADMIN_EXCLUSION_LIST_SUCCESS(
            "ADMIN_EXCLUSION_LIST_SUCCESS",
            "결손 제외 규칙 목록 조회에 성공했습니다."
    ),
    ADMIN_EXCLUSION_DELETE_SUCCESS(
            "ADMIN_EXCLUSION_DELETE_SUCCESS",
            "결손 제외 규칙을 해제했습니다."
    ),
    ADMIN_TRANSACTION_RECOLLECT_STARTED(
            "ADMIN_TRANSACTION_RECOLLECT_STARTED",
            "실거래 재수집을 시작했습니다."
    ),
    ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_SUCCESS(
            "ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_SUCCESS",
            "미매칭 실거래 묶음의 거리 추천 조회에 성공했습니다."
    ),
    ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_GEOCODED(
            "ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_GEOCODED",
            "미매칭 실거래 묶음의 대표 주소 위치를 다시 계산했습니다."
    );

    private final String code;
    private final String message;

    AdminTransactionResponseCode(String code, String message) {
        this.code = code;
        this.message = message;
    }

    @Override
    public String getCode() {
        return code;
    }

    @Override
    public String getMessage() {
        return message;
    }
}
