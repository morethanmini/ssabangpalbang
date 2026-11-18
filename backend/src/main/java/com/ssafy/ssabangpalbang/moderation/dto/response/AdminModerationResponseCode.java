package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum AdminModerationResponseCode implements ResponseCode {
    ADMIN_REPORT_INBOX_SUCCESS(
            "ADMIN_REPORT_INBOX_SUCCESS",
            "신고함 조회에 성공했습니다."
    ),
    ADMIN_REPORT_TARGET_GET_SUCCESS(
            "ADMIN_REPORT_TARGET_GET_SUCCESS",
            "신고 대상 조회에 성공했습니다."
    ),
    ADMIN_CONTENT_LIST_SUCCESS(
            "ADMIN_CONTENT_LIST_SUCCESS",
            "콘텐츠 검색에 성공했습니다."
    ),
    ADMIN_CONTENT_GET_SUCCESS(
            "ADMIN_CONTENT_GET_SUCCESS",
            "콘텐츠 조회에 성공했습니다."
    ),
    ADMIN_REPORT_DECISION_SUCCESS(
            "ADMIN_REPORT_DECISION_SUCCESS",
            "신고 판정을 반영했습니다."
    ),
    ADMIN_MEMBER_SANCTION_CREATE_SUCCESS(
            "ADMIN_MEMBER_SANCTION_CREATE_SUCCESS",
            "회원 제재를 부과했습니다."
    ),
    ADMIN_MEMBER_SANCTION_RELEASE_SUCCESS(
            "ADMIN_MEMBER_SANCTION_RELEASE_SUCCESS",
            "회원 제재를 해제했습니다."
    ),
    ADMIN_MEMBER_SANCTION_LIST_SUCCESS(
            "ADMIN_MEMBER_SANCTION_LIST_SUCCESS",
            "회원 제재 이력 조회에 성공했습니다."
    );

    private final String code;
    private final String message;

    AdminModerationResponseCode(String code, String message) {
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
