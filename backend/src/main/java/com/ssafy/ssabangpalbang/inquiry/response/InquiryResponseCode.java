package com.ssafy.ssabangpalbang.inquiry.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InquiryResponseCode implements ResponseCode {
    INQUIRY_SUCCESS("INQUIRY_SUCCESS", "상담 문의 요청을 처리했습니다."),
    INQUIRY_CAPABILITIES_SUCCESS("INQUIRY_CAPABILITIES_SUCCESS", "상담 문의 사용 가능 여부를 조회했습니다.");

    private final String code;
    private final String message;
}
