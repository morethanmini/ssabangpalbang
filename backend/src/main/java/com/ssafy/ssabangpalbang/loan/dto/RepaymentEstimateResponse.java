package com.ssafy.ssabangpalbang.loan.dto;

import com.ssafy.ssabangpalbang.loan.domain.RepaymentMethod;

import java.math.BigDecimal;
import java.util.List;

/**
 * 월 상환액 계산 결과(BE-007 2단계, 계약 DRAFT). 금액은 원 단위 정수다.
 * 한도(LTV·DSR)는 공식 규칙을 확인하지 못해 제공하지 않으며 {@link Limit}이 그 사실을 알려 준다.
 */
public record RepaymentEstimateResponse(
        RepaymentMethod method,
        long principalWon,
        BigDecimal annualRatePercent,
        int months,
        long firstPaymentWon,
        long lastPaymentWon,
        long totalPaymentWon,
        long totalInterestWon,
        List<Installment> schedule,
        Limit limit,
        Notices notices
) {

    public record Installment(int number, long paymentWon, long principalWon, long interestWon, long remainingBalanceWon) {
    }

    /** 한도는 검증된 규칙과 입력이 모두 있을 때만 산출한다. 이번 단계에는 규칙이 없다. */
    public record Limit(boolean available, String reason) {

        public static final String RULES_NOT_VERIFIED = "LIMIT_RULES_NOT_VERIFIED";

        public static Limit unavailable() {
            return new Limit(false, RULES_NOT_VERIFIED);
        }
    }

    /** 사용자에게 함께 보여 줘야 하는 안내. 승인·한도를 보장하지 않는다. */
    public record Notices(boolean approvalNotGuaranteed, boolean feesAndInsuranceIncluded, String rounding) {

        public static Notices standard() {
            return new Notices(true, false, "원 단위 HALF_UP, 마지막 회차에서 잔액 정리");
        }
    }
}
