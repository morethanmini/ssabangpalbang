package com.ssafy.ssabangpalbang.loan.domain;

import java.math.BigDecimal;

public record RepaymentInstallment(
        int number,
        BigDecimal payment,
        BigDecimal principal,
        BigDecimal interest,
        BigDecimal remainingBalance) {
}
