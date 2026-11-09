package com.ssafy.ssabangpalbang.loan.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.ssafy.ssabangpalbang.loan.domain.policy.LoanPurpose;
import com.ssafy.ssabangpalbang.loan.domain.policy.PolicyLoanApplicant;
import com.ssafy.ssabangpalbang.loan.domain.policy.RegionType;
import com.ssafy.ssabangpalbang.loan.dto.StrictIntegerDeserializers.IntegerOnly;
import com.ssafy.ssabangpalbang.loan.dto.StrictIntegerDeserializers.LongOnly;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 정책대출 조건 확인 요청(BE-008, 계약 DRAFT). 모든 항목은 선택이며 빠진 항목은 "모름"으로 판정한다.
 * 범위는 계산 자원 보호용 기술 한계이며 공식 정책값이 아니다. 정수 항목에 소수·문자열이 오면 잘라 받지 않고 400이다.
 * 입력은 저장·로그·LLM 전달을 하지 않는다.
 */
public record PolicyLoanCheckRequest(
        LoanPurpose purpose,

        @JsonDeserialize(using = IntegerOnly.class)
        @Min(value = 0, message = "나이를 확인해 주세요.")
        @Max(value = 150, message = "나이를 확인해 주세요.")
        Integer age,

        Boolean householder,
        Boolean singleHousehold,
        Boolean newlywed,
        Boolean firstTimeBuyer,

        @JsonDeserialize(using = IntegerOnly.class)
        @Min(value = 0, message = "자녀 수를 확인해 주세요.")
        @Max(value = 30, message = "자녀 수를 확인해 주세요.")
        Integer minorChildren,

        @JsonDeserialize(using = LongOnly.class)
        @Min(value = 0, message = "연소득을 확인해 주세요.")
        @Max(value = MAX_WON, message = "연소득을 확인해 주세요.")
        Long householdIncomeWon,

        @JsonDeserialize(using = LongOnly.class)
        @Min(value = 0, message = "연소득을 확인해 주세요.")
        @Max(value = MAX_WON, message = "연소득을 확인해 주세요.")
        Long borrowerIncomeWon,

        @JsonDeserialize(using = LongOnly.class)
        @Min(value = -MAX_WON, message = "순자산을 확인해 주세요.")
        @Max(value = MAX_WON, message = "순자산을 확인해 주세요.")
        Long netAssetWon,

        @JsonDeserialize(using = IntegerOnly.class)
        @Min(value = 0, message = "보유 주택 수를 확인해 주세요.")
        @Max(value = 1000, message = "보유 주택 수를 확인해 주세요.")
        Integer ownedHomeCount,

        @JsonDeserialize(using = LongOnly.class)
        @Min(value = 0, message = "주택 가격을 확인해 주세요.")
        @Max(value = MAX_WON, message = "주택 가격을 확인해 주세요.")
        Long housePriceWon,

        @DecimalMin(value = "0", message = "전용면적을 확인해 주세요.")
        @DecimalMax(value = "10000", message = "전용면적을 확인해 주세요.")
        @Digits(integer = 5, fraction = 2, message = "전용면적은 소수 2자리까지 입력할 수 있습니다.")
        BigDecimal exclusiveAreaM2,

        RegionType regionType,

        LocalDate contractDate
) {

    public static final long MAX_WON = 10_000_000_000_000L;

    public PolicyLoanApplicant toApplicant() {
        return new PolicyLoanApplicant(purpose, age, householder, singleHousehold, newlywed, firstTimeBuyer,
                minorChildren, householdIncomeWon, borrowerIncomeWon, netAssetWon, ownedHomeCount, housePriceWon,
                exclusiveAreaM2, regionType, contractDate);
    }

    /** 소득·자산 등 입력이 로그·예외 메시지에 남지 않도록 가린다. */
    @Override
    public String toString() {
        return "PolicyLoanCheckRequest[redacted]";
    }
}
