package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum ContentReportResponseCode implements ResponseCode {
    CONTENT_REPORT_CREATE_SUCCESS(
            "CONTENT_REPORT_CREATE_SUCCESS",
            "신고가 접수되었습니다."
    ),
    CONTENT_REPORT_ALREADY_RECEIVED(
            "CONTENT_REPORT_ALREADY_RECEIVED",
            "이미 접수된 신고입니다."
    ),
    CONTENT_REPORT_GET_SUCCESS(
            "CONTENT_REPORT_GET_SUCCESS",
            "신고 조회에 성공했습니다."
    );

    private final String code;
    private final String message;

    ContentReportResponseCode(String code, String message) {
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
