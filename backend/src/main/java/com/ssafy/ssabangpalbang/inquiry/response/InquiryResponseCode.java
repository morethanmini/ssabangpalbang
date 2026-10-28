package com.ssafy.ssabangpalbang.inquiry.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InquiryResponseCode implements ResponseCode {
    INQUIRY_CAPABILITIES_SUCCESS("INQUIRY_CAPABILITIES_SUCCESS", "현재 상담 문의 접수는 비활성 상태입니다.");

    private final String code;
    private final String message;
}
