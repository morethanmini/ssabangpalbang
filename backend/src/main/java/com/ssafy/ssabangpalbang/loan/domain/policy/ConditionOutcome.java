package com.ssafy.ssabangpalbang.loan.domain.policy;

/** 조건 하나의 판정. {@code detail}에는 입력 값을 넣지 않는다. */
public record ConditionOutcome(String key, String label, ConditionResult result, String detail) {
}
