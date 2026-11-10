package com.ssafy.ssabangpalbang.loan.domain.policy;

import java.util.List;

/**
 * 보금자리론 규칙 버전. 값은 한국주택금융공사 공식 상품소개 원문에서 확인한 것만 둔다.
 *
 * @param newlywedIncomeCapsByChildren 신혼부부 소득 상한 표(무자녀·1자녀·2자녀 이상)
 */
public record BogeumjariRules(
        RuleSource source,
        int adultAge,
        long maxHousePriceWon,
        int maxOtherHomes,
        long baseIncomeCapWon,
        List<Long> newlywedIncomeCapsByChildren,
        long newlywedBorrowerIncomeCapWon,
        long oneChildIncomeCapWon,
        long multiChildIncomeCapWon,
        String limitDescription,
        String temporaryTwoHomesNotice,
        List<String> institutionReviews,
        String finalReviewNotice
) {

    public BogeumjariRules {
        newlywedIncomeCapsByChildren = List.copyOf(newlywedIncomeCapsByChildren);
        institutionReviews = List.copyOf(institutionReviews);
    }

    /** 신혼부부 소득 상한(자녀 2명 이상은 마지막 값). */
    public long newlywedIncomeCap(int minorChildren) {
        int index = Math.min(Math.max(minorChildren, 0), newlywedIncomeCapsByChildren.size() - 1);
        return newlywedIncomeCapsByChildren.get(index);
    }
}
