package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum MemberBlockResponseCode implements ResponseCode {
    BLOCKED(
            "MEMBER_BLOCKED",
            "사용자를 차단했습니다."
    ),
    ALREADY_BLOCKED(
            "MEMBER_ALREADY_BLOCKED",
            "이미 차단한 사용자입니다."
    ),
    UNBLOCKED(
            "MEMBER_UNBLOCKED",
            "사용자 차단을 해제했습니다."
    ),
    ALREADY_UNBLOCKED(
            "MEMBER_ALREADY_UNBLOCKED",
            "차단하지 않은 사용자입니다."
    ),
    BLOCK_LIST_RETRIEVED(
            "MEMBER_BLOCK_LIST_SUCCESS",
            "차단 목록 조회에 성공했습니다."
    );

    private final String code;
    private final String message;

    MemberBlockResponseCode(String code, String message) {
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
