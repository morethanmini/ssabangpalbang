package com.ssafy.ssabangpalbang.residenceevidence.code;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum ResidenceEvidenceSuccessCode implements ResponseCode {

    RESIDENCE_EVIDENCE_VIEW_URL_ISSUED(
            "RESIDENCE_EVIDENCE_VIEW_URL_ISSUED",
            "증빙 열람 주소를 발급했습니다."
    );

    private final String code;
    private final String message;

    ResidenceEvidenceSuccessCode(String code, String message) {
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
