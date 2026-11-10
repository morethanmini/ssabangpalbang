package com.ssafy.ssabangpalbang.loan.domain.policy;

/** 조건 하나의 판정 결과. */
public enum ConditionResult {
    /** 입력이 공식 조건을 충족한다. */
    MET,
    /** 입력이 공식 조건을 벗어난다. */
    NOT_MET,
    /** 판정에 필요한 입력이 없다. 적격으로 보지 않는다. */
    UNKNOWN_INPUT,
    /** 공식 예외·해석이 있어 기관 확인이 필요하다. 적격으로 보지 않는다. */
    REVIEW_REQUIRED,
    /** 이 사용자에게 해당하지 않는 조건이다. */
    NOT_APPLICABLE
}
