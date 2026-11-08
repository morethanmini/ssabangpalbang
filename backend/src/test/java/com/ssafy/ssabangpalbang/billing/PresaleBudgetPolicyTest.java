package com.ssafy.ssabangpalbang.billing;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.*;

class PresaleBudgetPolicyTest {
    @Test void exactGrossCapIsFundedAndNotAutomaticallyExhausted() {
        assertThat(PresaleBudgetPolicy.within(new BigDecimal("11000"),new BigDecimal("11000"))).isTrue();
        assertThat(PresaleBudgetPolicy.within(new BigDecimal("11001"),new BigDecimal("11000"))).isTrue();
    }
    @Test void taxCannotBeExcludedToFitAnOtherwiseExceededCap() {
        assertThat(PresaleBudgetPolicy.within(new BigDecimal("10500"),new BigDecimal("11000"))).isFalse();
        assertThat(PresaleBudgetPolicy.within(new BigDecimal("10000"),new BigDecimal("11000"))).isFalse();
    }
    @Test void missingCapIsOptionalButZeroCapOnlyFundsZeroGross() {
        assertThat(PresaleBudgetPolicy.within(null,new BigDecimal("11000"))).isTrue();
        assertThat(PresaleBudgetPolicy.within(BigDecimal.ZERO,BigDecimal.ZERO)).isTrue();
        assertThat(PresaleBudgetPolicy.within(BigDecimal.ZERO,BigDecimal.ONE)).isFalse();
        assertThat(PresaleBudgetPolicy.within(null,new BigDecimal("-1"))).isFalse();
    }
    @Test void largeSumsAreComparedExactlyWithoutLongOverflow() {
        assertThat(PresaleBudgetPolicy.within(new BigDecimal("999999999999999999"),new BigDecimal("1000000000000000000"))).isFalse();
    }
}
