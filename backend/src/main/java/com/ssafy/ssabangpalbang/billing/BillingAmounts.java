package com.ssafy.ssabangpalbang.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** KRW only. Neither a tax rate nor a rounding policy is inferred. */
public record BillingAmounts(long net, long tax, long total) {
    public static BillingAmounts calculate(long unitPrice, long quantity, int vatBps, RoundingMode rounding) {
        if (unitPrice < 0 || quantity < 0 || vatBps < 0 || vatBps > 10000
                || (rounding != RoundingMode.DOWN && rounding != RoundingMode.HALF_UP))
            throw new IllegalArgumentException("Invalid monetary terms");
        try {
            long net = Math.multiplyExact(unitPrice, quantity);
            long tax = BigDecimal.valueOf(net).multiply(BigDecimal.valueOf(vatBps))
                    .divide(BigDecimal.valueOf(10000), 0, rounding).longValueExact();
            return new BillingAmounts(net, tax, Math.addExact(net, tax));
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Money overflow");
        }
    }
}
