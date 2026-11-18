package com.ssafy.ssabangpalbang.admin.code;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum AdminAuthSuccessCode implements ResponseCode {

    LOGIN_SUCCESS(
            "ADMIN_LOGIN_SUCCESS",
            "관리자 로그인에 성공했습니다."
    ),
    SESSION_FOUND(
            "ADMIN_SESSION_FOUND",
            "관리자 세션을 확인했습니다."
    ),
    LOGOUT_SUCCESS(
            "ADMIN_LOGOUT_SUCCESS",
            "로그아웃되었습니다."
    );

    private final String code;
    private final String message;

    AdminAuthSuccessCode(String code, String message) {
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
