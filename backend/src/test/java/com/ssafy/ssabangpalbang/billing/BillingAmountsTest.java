package com.ssafy.ssabangpalbang.billing;

import org.junit.jupiter.api.Test;
import java.math.RoundingMode;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;

class BillingAmountsTest {
    @Test void calculatesExactWonAndExplicitTaxRounding() {
        assertThat(BillingAmounts.calculate(10001,3,1000,RoundingMode.DOWN))
            .isEqualTo(new BillingAmounts(30003,3000,33003));
        assertThat(BillingAmounts.calculate(15,1,1000,RoundingMode.HALF_UP))
            .isEqualTo(new BillingAmounts(15,2,17));
        assertThat(BillingAmounts.calculate(100,0,0,RoundingMode.DOWN)).isEqualTo(new BillingAmounts(0,0,0));
    }
    @Test void rejectsNegativeValuesUnsupportedRoundingAndOverflow() {
        assertThatThrownBy(()->BillingAmounts.calculate(-1,1,1000,RoundingMode.DOWN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->BillingAmounts.calculate(1,-1,1000,RoundingMode.DOWN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->BillingAmounts.calculate(1,1,10001,RoundingMode.DOWN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->BillingAmounts.calculate(1,1,1000,RoundingMode.UP)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->BillingAmounts.calculate(Long.MAX_VALUE,2,0,RoundingMode.DOWN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->BillingAmounts.calculate(Long.MAX_VALUE,1,1000,RoundingMode.DOWN)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void missingPoliciesRemainIncompleteAndDoNotBecomeZeroPrice() {
        var t=new BillingTerms("PRESALE",1,"contract-test","v1",LocalDate.parse("2026-11-01"),LocalDate.parse("2026-12-01"),
            null,null,null,null,null,null,null,null,null,null);
        assertThat(t.complete()).isFalse();
        assertThatThrownBy(()->t.amounts(1)).isInstanceOf(IllegalArgumentException.class);
    }
}
