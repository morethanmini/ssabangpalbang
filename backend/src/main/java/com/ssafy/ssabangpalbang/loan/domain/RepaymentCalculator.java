package com.ssafy.ssabangpalbang.loan.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** 월 상환액을 서버에서 결정적으로 계산한다. 금액은 원 단위(HALF_UP), 마지막 회차에서 잔액을 정리한다. */
public final class RepaymentCalculator {

    private static final MathContext MC = new MathContext(40, RoundingMode.HALF_EVEN);
    private static final BigDecimal PERCENT_PER_MONTH = BigDecimal.valueOf(1200);

    private RepaymentCalculator() {
    }

    public static RepaymentSchedule calculate(
            RepaymentMethod method, BigDecimal principal, BigDecimal annualRatePercent, int months) {
        if (method == null || principal == null || annualRatePercent == null) {
            throw new IllegalArgumentException("상환 방식, 원금, 연이율은 필수입니다.");
        }
        if (principal.signum() <= 0) {
            throw new IllegalArgumentException("대출 원금은 0보다 커야 합니다.");
        }
        if (annualRatePercent.signum() < 0) {
            throw new IllegalArgumentException("연이율은 음수일 수 없습니다.");
        }
        if (months < 1) {
            throw new IllegalArgumentException("상환 개월 수는 1 이상이어야 합니다.");
        }
        BigDecimal monthlyRate = annualRatePercent.divide(PERCENT_PER_MONTH, MC);
        List<RepaymentInstallment> result = method == RepaymentMethod.EQUAL_PAYMENT
                ? equalPayment(principal, monthlyRate, months)
                : equalPrincipal(principal, monthlyRate, months);
        return new RepaymentSchedule(method, principal, annualRatePercent, months, result);
    }

    private static List<RepaymentInstallment> equalPayment(BigDecimal principal, BigDecimal r, int n) {
        BigDecimal pmt;
        if (r.signum() == 0) {
            pmt = principal.divide(BigDecimal.valueOf(n), 0, RoundingMode.HALF_UP);
        } else {
            BigDecimal growth = BigDecimal.ONE.add(r).pow(n, MC);
            pmt = principal.multiply(r).multiply(growth).divide(growth.subtract(BigDecimal.ONE), MC)
                    .setScale(0, RoundingMode.HALF_UP);
        }
        List<RepaymentInstallment> result = new ArrayList<>(n);
        BigDecimal balance = principal;
        for (int i = 1; i <= n; i++) {
            BigDecimal interest = balance.multiply(r).setScale(0, RoundingMode.HALF_UP);
            BigDecimal principalPart;
            BigDecimal payment;
            if (i == n) {
                principalPart = balance;
                payment = principalPart.add(interest);
            } else {
                payment = pmt;
                principalPart = payment.subtract(interest);
                if (principalPart.compareTo(balance) > 0) {
                    principalPart = balance;
                    payment = principalPart.add(interest);
                }
            }
            balance = balance.subtract(principalPart);
            result.add(new RepaymentInstallment(i, payment, principalPart, interest, balance));
        }
        return result;
    }

    private static List<RepaymentInstallment> equalPrincipal(BigDecimal principal, BigDecimal r, int n) {
        BigDecimal base = principal.divide(BigDecimal.valueOf(n), 0, RoundingMode.HALF_UP);
        List<RepaymentInstallment> result = new ArrayList<>(n);
        BigDecimal balance = principal;
        for (int i = 1; i <= n; i++) {
            BigDecimal interest = balance.multiply(r).setScale(0, RoundingMode.HALF_UP);
            BigDecimal principalPart = (i == n || base.compareTo(balance) > 0) ? balance : base;
            balance = balance.subtract(principalPart);
            result.add(new RepaymentInstallment(i, principalPart.add(interest), principalPart, interest, balance));
        }
        return result;
    }
}
