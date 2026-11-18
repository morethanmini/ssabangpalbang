package com.ssafy.ssabangpalbang.loan.domain.policy;

import java.util.List;

/** 상품 하나의 조건 확인 결과. 결과마다 규칙 기준일·공식 출처·기관 최종 심사 안내를 담는다. */
public record ProductEvaluation(
        PolicyLoanProduct product,
        ProductVerdict verdict,
        RuleSource source,
        boolean ruleStale,
        List<ConditionOutcome> conditions,
        LimitGuide limitGuide,
        List<String> institutionReviews,
        String finalReviewNotice
) {
}
