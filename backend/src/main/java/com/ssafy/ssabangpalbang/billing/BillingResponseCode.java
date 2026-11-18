package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.global.response.ResponseCode;

public enum BillingResponseCode implements ResponseCode {
    BILLING_SUCCESS;
    public String getCode() {return name();}
    public String getMessage() {return "테스트 계약·청구 원장 요청을 처리했습니다.";}
}
