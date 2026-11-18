package com.ssafy.ssabangpalbang.identityverification.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum IdentityVerificationResponseCode implements ResponseCode {
    IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS("IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS",
            "본인확인 사용 가능 여부를 조회했습니다."),
    IDENTITY_VERIFICATION_REQUEST_SUCCESS("IDENTITY_VERIFICATION_REQUEST_SUCCESS","본인확인 요청을 준비했습니다."),
    IDENTITY_VERIFICATION_STATUS_SUCCESS("IDENTITY_VERIFICATION_STATUS_SUCCESS","본인확인 상태를 확인했습니다."),
    IDENTITY_VERIFICATION_NAME_SUCCESS("IDENTITY_VERIFICATION_NAME_SUCCESS","심사용 본인확인 정보를 조회했습니다.");

    private final String code;
    private final String message;
}
