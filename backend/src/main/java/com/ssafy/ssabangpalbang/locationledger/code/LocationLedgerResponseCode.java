package com.ssafy.ssabangpalbang.locationledger.code;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum LocationLedgerResponseCode implements ResponseCode {

    LOCATION_USAGE_RETRIEVED(
            "LOCATION_USAGE_RETRIEVED",
            "위치정보 이용 기록을 조회했습니다."
    ),
    ADMIN_LOCATION_USAGE_RETRIEVED(
            "ADMIN_LOCATION_USAGE_RETRIEVED",
            "회원의 위치정보 이용 기록을 조회했습니다."
    ),
    LOCATION_CONSENT_RETRIEVED(
            "LOCATION_CONSENT_RETRIEVED",
            "위치정보 이용 동의 상태를 조회했습니다."
    ),
    LOCATION_CONSENT_AGREED(
            "LOCATION_CONSENT_AGREED",
            "위치정보 이용에 동의했습니다."
    ),
    LOCATION_CONSENT_WITHDRAWN(
            "LOCATION_CONSENT_WITHDRAWN",
            "위치정보 이용 동의를 철회했습니다."
    );

    private final String code;
    private final String message;

    LocationLedgerResponseCode(String code, String message) {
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
