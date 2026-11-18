package com.ssafy.ssabangpalbang.loan.domain.policy;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 사용자가 입력한 조건. 모든 값은 선택이며 null은 "모름"이다. 모르는 조건은 적격으로 보지 않는다.
 * 소득·자산은 민감정보라 저장·로그·LLM 전달을 하지 않는다({@link #toString()}도 가린다).
 *
 * @param ownedHomeCount     이번에 사려는 주택을 제외하고 부부(세대)가 가진 주택 수
 * @param householdIncomeWon 부부 합산(미혼은 본인) 연소득
 * @param borrowerIncomeWon  채무자 본인 연소득(보금자리론 신혼소득특례 확인용)
 * @param contractDate       매매계약일(디딤돌 한도 개정 전후 구분용)
 */
public record PolicyLoanApplicant(
        LoanPurpose purpose,
        Integer age,
        Boolean householder,
        Boolean singleHousehold,
        Boolean newlywed,
        Boolean firstTimeBuyer,
        Integer minorChildren,
        Long householdIncomeWon,
        Long borrowerIncomeWon,
        Long netAssetWon,
        Integer ownedHomeCount,
        Long housePriceWon,
        BigDecimal exclusiveAreaM2,
        RegionType regionType,
        LocalDate contractDate
) {

    @Override
    public String toString() {
        return "PolicyLoanApplicant[redacted]";
    }
}
