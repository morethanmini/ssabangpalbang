package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum UgcRulesAgreementResponseCode implements ResponseCode {
    RETRIEVED(
            "UGC_RULES_AGREEMENT_SUCCESS",
            "이용 규칙 동의 상태 조회에 성공했습니다."
    ),
    AGREED(
            "UGC_RULES_AGREED",
            "이용 규칙에 동의했습니다."
    );

    private final String code;
    private final String message;

    UgcRulesAgreementResponseCode(String code, String message) {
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
