package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum MemberSanctionResponseCode implements ResponseCode {
    MY_SANCTIONS_RETRIEVED(
            "MY_SANCTIONS_SUCCESS",
            "내 제재 조회에 성공했습니다."
    );

    private final String code;
    private final String message;

    MemberSanctionResponseCode(String code, String message) {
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
