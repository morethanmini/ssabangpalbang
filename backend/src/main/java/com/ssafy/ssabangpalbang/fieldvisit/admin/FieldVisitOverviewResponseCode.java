package com.ssafy.ssabangpalbang.fieldvisit.admin;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum FieldVisitOverviewResponseCode implements ResponseCode {
    FIELD_VISIT_OVERVIEW_SUCCESS("FIELD_VISIT_OVERVIEW_SUCCESS", "당일 임장 현황을 조회했습니다.");

    private final String code;
    private final String message;
}
