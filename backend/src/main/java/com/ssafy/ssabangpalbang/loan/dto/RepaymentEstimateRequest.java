package com.ssafy.ssabangpalbang.loan.dto;

import com.ssafy.ssabangpalbang.loan.domain.RepaymentMethod;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * 월 상환액 계산 요청(BE-007 2단계, 계약 DRAFT). 상한은 계산 자원 보호를 위한 기술 안전 한계이며 공식 정책값이 아니다.
 * 입력은 저장·로그에 남기지 않는다.
 */
public record RepaymentEstimateRequest(
        @NotNull(message = "상환 방식을 입력해 주세요.")
        RepaymentMethod method,

        @NotNull(message = "대출 원금을 입력해 주세요.")
        @Min(value = 1, message = "대출 원금은 1원 이상이어야 합니다.")
        @Max(value = MAX_PRINCIPAL_WON, message = "대출 원금이 너무 큽니다.")
        Long principalWon,

        @NotNull(message = "연이율을 입력해 주세요.")
        @DecimalMin(value = "0", message = "연이율은 0% 이상이어야 합니다.")
        @DecimalMax(value = "100", message = "연이율은 100% 이하여야 합니다.")
        @Digits(integer = 3, fraction = 4, message = "연이율은 소수 4자리까지 입력할 수 있습니다.")
        BigDecimal annualRatePercent,

        @NotNull(message = "상환 개월 수를 입력해 주세요.")
        @Min(value = 1, message = "상환 개월 수는 1 이상이어야 합니다.")
        @Max(value = MAX_MONTHS, message = "상환 개월 수는 600 이하여야 합니다.")
        Integer months,

        /** true이면 회차별 상환표를 함께 돌려준다(기본 false). */
        Boolean includeSchedule
) {

    public static final long MAX_PRINCIPAL_WON = 10_000_000_000_000L;
    public static final int MAX_MONTHS = 600;

    public boolean wantsSchedule() {
        return Boolean.TRUE.equals(includeSchedule);
    }

    /** 입력 금액이 로그·예외 메시지에 남지 않도록 가린다. */
    @Override
    public String toString() {
        return "RepaymentEstimateRequest[redacted]";
    }
}
