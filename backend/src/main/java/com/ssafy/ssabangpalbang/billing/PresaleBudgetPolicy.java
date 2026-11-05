package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.global.error.*;
import java.math.BigDecimal;

/** Approved 2026-11-04: gross contract cap, not a per-click spending counter. */
public final class PresaleBudgetPolicy {
    private PresaleBudgetPolicy() {}
    public static boolean within(BigDecimal cap,BigDecimal gross) {
        return gross!=null&&gross.signum()>=0&&(cap==null||(cap.signum()>=0&&gross.compareTo(cap)<=0));
    }
    public static void require(BigDecimal cap,long gross) {
        if(!within(cap,BigDecimal.valueOf(gross)))throw new BusinessException(ErrorCode.BILLING_BUDGET_EXCEEDED);
    }
}
