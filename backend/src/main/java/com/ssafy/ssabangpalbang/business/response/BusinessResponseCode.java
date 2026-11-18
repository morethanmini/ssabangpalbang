package com.ssafy.ssabangpalbang.business.response;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum BusinessResponseCode implements ResponseCode {
    BUSINESS_CREATED("BUSINESS_CREATED", "업체 정보를 등록했습니다."),
    BUSINESS_ALREADY_CREATED("BUSINESS_ALREADY_CREATED", "이미 등록된 업체 정보입니다."),
    BUSINESS_GET_SUCCESS("BUSINESS_GET_SUCCESS", "업체 정보를 조회했습니다."),
    BUSINESS_LIST_SUCCESS("BUSINESS_LIST_SUCCESS", "업체 목록을 조회했습니다."),
    BUSINESS_AUDIT_SUCCESS("BUSINESS_AUDIT_SUCCESS", "업체 변경 이력을 조회했습니다."),
    BUSINESS_LINKS_SUCCESS("BUSINESS_LINKS_SUCCESS", "업체에 연결된 콘텐츠 수를 조회했습니다."),
    BUSINESS_UPDATED("BUSINESS_UPDATED", "업체 정보를 수정했습니다."),
    BUSINESS_STATUS_CHANGED("BUSINESS_STATUS_CHANGED", "업체 상태를 변경했습니다."),
    BUSINESS_DELETED("BUSINESS_DELETED", "업체 정보를 논리 삭제했습니다.");

    private final String code;
    private final String message;
}
