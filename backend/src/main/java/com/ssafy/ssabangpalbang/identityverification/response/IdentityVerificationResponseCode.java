package com.ssafy.ssabangpalbang.identityverification.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum IdentityVerificationResponseCode implements ResponseCode {
    IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS("IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS",
            "현재 본인확인 및 거주 인증은 비활성 상태입니다.");

    private final String code;
    private final String message;
}
