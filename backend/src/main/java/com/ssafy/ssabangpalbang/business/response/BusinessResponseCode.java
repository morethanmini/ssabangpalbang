package com.ssafy.ssabangpalbang.business.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum BusinessResponseCode implements ResponseCode {
    BUSINESS_DRAFT_CREATED("BUSINESS_DRAFT_CREATED", "사업자 등록 초안이 생성되었습니다."),
    BUSINESS_DRAFT_ALREADY_CREATED("BUSINESS_DRAFT_ALREADY_CREATED", "이미 생성된 사업자 등록 초안입니다.");

    private final String code;
    private final String message;
}
