package com.ssafy.ssabangpalbang.loan.dto;

import com.ssafy.ssabangpalbang.loan.domain.policy.ConditionOutcome;
import com.ssafy.ssabangpalbang.loan.domain.policy.ConditionResult;
import com.ssafy.ssabangpalbang.loan.domain.policy.LimitGuide;
import com.ssafy.ssabangpalbang.loan.domain.policy.ProductEvaluation;
import com.ssafy.ssabangpalbang.loan.domain.policy.ProductVerdict;

import java.time.LocalDate;
import java.util.List;

/**
 * 정책대출 조건 확인 결과(BE-008, 계약 DRAFT). 상품 순서는 고정이며 추천 순위가 아니다.
 * 입력 값을 되돌려주지 않고 조건별 결과만 담는다.
 */
public record PolicyLoanCheckResponse(
        LocalDate evaluatedOn,
        List<Product> products,
        Notices notices
) {

    public static PolicyLoanCheckResponse of(LocalDate evaluatedOn, List<ProductEvaluation> evaluations) {
        return new PolicyLoanCheckResponse(evaluatedOn,
                evaluations.stream().map(Product::from).toList(), Notices.standard());
    }

    public record Product(
            String productKey,
            String productName,
            String operator,
            ProductVerdict verdict,
            String ruleVersion,
            LocalDate ruleBasisDate,
            LocalDate effectiveFrom,
            boolean ruleStale,
            String officialUrl,
            List<Condition> conditions,
            Limit limitGuide,
            List<String> institutionReviews,
            String finalReviewNotice
    ) {

        static Product from(ProductEvaluation e) {
            return new Product(
                    e.product().name(),
                    e.product().displayName(),
                    e.product().operator(),
                    e.verdict(),
                    e.source().version(),
                    e.source().sourceCheckedOn(),
                    e.source().effectiveFrom(),
                    e.ruleStale(),
                    e.source().sourceUrl(),
                    e.conditions().stream().map(Condition::from).toList(),
                    Limit.from(e.limitGuide()),
                    e.institutionReviews(),
                    e.finalReviewNotice());
        }
    }

    public record Condition(String key, String label, ConditionResult result, String detail) {

        static Condition from(ConditionOutcome c) {
            return new Condition(c.key(), c.label(), c.result(), c.detail());
        }
    }

    public record Limit(boolean available, String reason, String ruleVersion, Long maxAmountWon, String description) {

        static Limit from(LimitGuide g) {
            return new Limit(g.available(), g.reason(), g.ruleVersion(), g.maxAmountWon(), g.description());
        }
    }

    /** 화면이 함께 보여 줘야 하는 안내. 승인·대출 가능을 보장하지 않고 추천 순위·신청 대행을 하지 않는다. */
    public record Notices(boolean approvalNotGuaranteed, boolean notRecommendationRanking, boolean noApplicationService,
                          String summary) {

        public static Notices standard() {
            return new Notices(true, true, true,
                    "공식 안내 기준으로 입력한 조건을 비교한 참고 정보입니다. 최종 심사와 승인은 각 기관이 하며, "
                            + "신청 전 공식 안내와 취급 기관에서 확인해 주세요.");
        }
    }
}
