package com.ssafy.ssabangpalbang.loan.domain;

import java.math.BigDecimal;
import java.util.List;

public record RepaymentSchedule(
        RepaymentMethod method,
        BigDecimal principal,
        BigDecimal annualRatePercent,
        int months,
        List<RepaymentInstallment> rows) {

    public RepaymentSchedule {
        rows = List.copyOf(rows);
    }

    public BigDecimal totalPayment() {
        return rows.stream().map(RepaymentInstallment::payment).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal totalInterest() {
        return rows.stream().map(RepaymentInstallment::interest).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal firstPayment() {
        return rows.get(0).payment();
    }
}
