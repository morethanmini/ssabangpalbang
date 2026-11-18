package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

/** 관리자 기존 매칭 검수·재연결 API 응답 코드(S15P31F104-226). */
public enum RelinkResponseCode implements ResponseCode {
    ADMIN_TRANSACTION_LINKS_SUCCESS(
            "ADMIN_TRANSACTION_LINKS_SUCCESS",
            "실거래 연결 검수 목록 조회에 성공했습니다."
    ),
    ADMIN_TRANSACTION_LINK_TRANSACTIONS_SUCCESS(
            "ADMIN_TRANSACTION_LINK_TRANSACTIONS_SUCCESS",
            "연결된 저장 거래 조회에 성공했습니다."
    ),
    ADMIN_TRANSACTION_LINK_REVIEW_SUCCESS(
            "ADMIN_TRANSACTION_LINK_REVIEW_SUCCESS",
            "연결 검수 상태를 저장했습니다."
    ),
    ADMIN_RELINK_PREVIEW_SUCCESS(
            "ADMIN_RELINK_PREVIEW_SUCCESS",
            "재연결 결과를 미리 계산했습니다."
    ),
    ADMIN_RELINK_SUCCESS(
            "ADMIN_RELINK_SUCCESS",
            "재연결을 완료했습니다."
    ),
    ADMIN_RELINK_PARTIAL(
            "ADMIN_RELINK_PARTIAL",
            "재연결이 일부만 반영된 채 멈췄습니다. 재시도해 주세요."
    ),
    ADMIN_RELINK_FAILED(
            "ADMIN_RELINK_FAILED",
            "재연결에 실패해 바뀐 것이 없습니다. 재시도해 주세요."
    ),
    ADMIN_RELINK_HISTORIES_SUCCESS(
            "ADMIN_RELINK_HISTORIES_SUCCESS",
            "재연결 이력 조회에 성공했습니다."
    ),
    ADMIN_RELINK_ITEMS_SUCCESS(
            "ADMIN_RELINK_ITEMS_SUCCESS",
            "재연결 항목 조회에 성공했습니다."
    );

    private final String code;
    private final String message;

    RelinkResponseCode(String code, String message) {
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
