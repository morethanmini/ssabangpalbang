package com.ssafy.ssabangpalbang.loan.domain.policy;

/** 주택 구입 목적. 두 상품 모두 실거주(전입) 요건이 있어 투자 목적은 조건 불충족이다. */
public enum LoanPurpose {
    OWNER_OCCUPANCY,
    INVESTMENT
}
