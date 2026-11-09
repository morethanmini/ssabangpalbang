package com.ssafy.ssabangpalbang.loan.domain.policy;

/** 상품별 종합 결과. 대출 가능·승인을 뜻하지 않는다. */
public enum ProductVerdict {
    /** 입력한 조건이 공식 안내 기준을 모두 충족한다(참고용). */
    REFERENCE_POSSIBLE,
    /** 입력이 없거나 기관 확인이 필요한 조건이 있거나 규칙 확인일이 오래됐다. */
    NEEDS_CHECK,
    /** 공식 안내 기준을 벗어난 조건이 있다. */
    CONDITIONS_NOT_MET
}
