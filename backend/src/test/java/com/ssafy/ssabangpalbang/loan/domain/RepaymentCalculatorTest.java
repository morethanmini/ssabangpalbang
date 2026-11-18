package com.ssafy.ssabangpalbang.loan.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RepaymentCalculatorTest {

    private static BigDecimal won(long v) {
        return BigDecimal.valueOf(v);
    }

    @Test
    void 원리금균등_1억_4_5퍼센트_360개월_월상환액은_506685원이다() {
        RepaymentSchedule s = RepaymentCalculator.calculate(
                RepaymentMethod.EQUAL_PAYMENT, won(100_000_000), new BigDecimal("4.5"), 360);

        assertThat(s.firstPayment()).isEqualByComparingTo("506685");
        assertThat(s.rows()).hasSize(360);
        assertThat(s.rows().get(0).interest()).isEqualByComparingTo("375000");
        assertThat(s.rows().get(359).remainingBalance()).isEqualByComparingTo("0");
        assertThat(sumPrincipal(s)).isEqualByComparingTo(s.principal());
        assertThat(s.totalPayment().subtract(s.totalInterest())).isEqualByComparingTo(s.principal());
        // 독립 계산(506,685 x 360 = 182,406,600) 대비 마지막 회차 보정 범위 안이다.
        assertThat(s.totalPayment().subtract(won(182_406_600)).abs()).isLessThan(won(360));
    }

    @Test
    void 이자율_0퍼센트는_원금을_균등_분할하고_마지막_회차에서_보정한다() {
        RepaymentSchedule s = RepaymentCalculator.calculate(
                RepaymentMethod.EQUAL_PAYMENT, won(1_000), BigDecimal.ZERO, 3);

        assertThat(s.rows().get(0).payment()).isEqualByComparingTo("333");
        assertThat(s.rows().get(1).payment()).isEqualByComparingTo("333");
        assertThat(s.rows().get(2).payment()).isEqualByComparingTo("334");
        assertThat(s.totalInterest()).isEqualByComparingTo("0");
    }

    @Test
    void 최소_기간_1개월은_원금과_한달_이자를_한번에_상환한다() {
        RepaymentSchedule s = RepaymentCalculator.calculate(
                RepaymentMethod.EQUAL_PAYMENT, won(1_200_000), new BigDecimal("12"), 1);

        assertThat(s.rows()).hasSize(1);
        assertThat(s.firstPayment()).isEqualByComparingTo("1212000");
        assertThat(s.rows().get(0).remainingBalance()).isEqualByComparingTo("0");
    }

    @Test
    void 원금균등_첫_회차와_마지막_회차를_검증한다() {
        RepaymentSchedule s = RepaymentCalculator.calculate(
                RepaymentMethod.EQUAL_PRINCIPAL, won(120_000_000), new BigDecimal("6"), 12);

        RepaymentInstallment first = s.rows().get(0);
        RepaymentInstallment last = s.rows().get(11);
        assertThat(first.principal()).isEqualByComparingTo("10000000");
        assertThat(first.interest()).isEqualByComparingTo("600000");
        assertThat(first.payment()).isEqualByComparingTo("10600000");
        assertThat(last.principal()).isEqualByComparingTo("10000000");
        assertThat(last.interest()).isEqualByComparingTo("50000");
        assertThat(last.remainingBalance()).isEqualByComparingTo("0");
        // 총이자 = 원금 x 월이율 x (n+1)/2 = 120,000,000 x 0.005 x 6.5
        assertThat(s.totalInterest()).isEqualByComparingTo("3900000");
        assertThat(sumPrincipal(s)).isEqualByComparingTo(s.principal());
    }

    @Test
    void 나누어떨어지지_않는_원금도_원금_합계가_항상_일치한다() {
        for (RepaymentMethod m : RepaymentMethod.values()) {
            RepaymentSchedule s = RepaymentCalculator.calculate(m, won(100_000_001), new BigDecimal("3.37"), 37);
            assertThat(sumPrincipal(s)).isEqualByComparingTo(s.principal());
            assertThat(s.rows().get(36).remainingBalance()).isEqualByComparingTo("0");
        }
    }

    @Test
    void 잘못된_입력은_거부한다() {
        assertThatThrownBy(() -> RepaymentCalculator.calculate(RepaymentMethod.EQUAL_PAYMENT, won(0), BigDecimal.ONE, 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RepaymentCalculator.calculate(RepaymentMethod.EQUAL_PAYMENT, won(1000), new BigDecimal("-1"), 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RepaymentCalculator.calculate(RepaymentMethod.EQUAL_PAYMENT, won(1000), BigDecimal.ONE, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RepaymentCalculator.calculate(null, won(1000), BigDecimal.ONE, 12))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static BigDecimal sumPrincipal(RepaymentSchedule s) {
        return s.rows().stream().map(RepaymentInstallment::principal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
