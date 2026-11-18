package com.ssafy.ssabangpalbang.loan.domain.policy;

/**
 * 조건을 확인하는 정책대출 상품. 순서는 고정이며 추천 순위가 아니다.
 */
public enum PolicyLoanProduct {
    BOGEUMJARI("보금자리론", "한국주택금융공사"),
    DIDIMDOL("내집마련 디딤돌대출", "주택도시기금(수탁은행 취급)");

    private final String displayName;
    private final String operator;

    PolicyLoanProduct(String displayName, String operator) {
        this.displayName = displayName;
        this.operator = operator;
    }

    public String displayName() {
        return displayName;
    }

    public String operator() {
        return operator;
    }
}
