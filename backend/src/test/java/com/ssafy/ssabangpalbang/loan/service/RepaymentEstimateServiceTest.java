package com.ssafy.ssabangpalbang.loan.service;

import com.ssafy.ssabangpalbang.loan.domain.RepaymentMethod;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateRequest;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateResponse;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateResponse.Installment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** 독립 계산(Python Decimal로 따로 구한 값)과 대조한다. 합계·잔액·한도 안내 필드까지 확인한다. */
class RepaymentEstimateServiceTest {

    private final RepaymentEstimateService service = new RepaymentEstimateService();

    private static RepaymentEstimateRequest request(RepaymentMethod method, long principal, String rate,
                                                    int months, boolean schedule) {
        return new RepaymentEstimateRequest(method, principal, new BigDecimal(rate), months, schedule);
    }

    @Test
    void 원리금균등_1억_4퍼센트_360개월은_독립_계산과_같다() {
        RepaymentEstimateResponse r = service.estimate(
                request(RepaymentMethod.EQUAL_PAYMENT, 100_000_000L, "4", 360, false));

        assertThat(r.firstPaymentWon()).isEqualTo(477_415L);
        assertThat(r.lastPaymentWon()).isEqualTo(477_620L);
        assertThat(r.totalInterestWon()).isEqualTo(71_869_605L);
        assertThat(r.totalPaymentWon()).isEqualTo(171_869_605L);
        assertThat(r.totalPaymentWon()).isEqualTo(r.principalWon() + r.totalInterestWon());
        assertThat(r.schedule()).isEmpty();
    }

    @Test
    void 원금균등_1억2천만_3_6퍼센트_12개월은_첫_마지막_회차와_이자가_독립_계산과_같다() {
        RepaymentEstimateResponse r = service.estimate(
                request(RepaymentMethod.EQUAL_PRINCIPAL, 120_000_000L, "3.6", 12, true));

        assertThat(r.firstPaymentWon()).isEqualTo(10_360_000L);
        assertThat(r.lastPaymentWon()).isEqualTo(10_030_000L);
        assertThat(r.totalInterestWon()).isEqualTo(2_340_000L);
        assertThat(r.schedule()).hasSize(12);
        assertThat(r.schedule().get(0).paymentWon()).isEqualTo(10_360_000L);
        assertThat(r.schedule().get(11).remainingBalanceWon()).isZero();
    }

    @Test
    void 회차별_상환표의_원금_합은_원금이고_이자_합은_총이자이다() {
        RepaymentEstimateResponse r = service.estimate(
                request(RepaymentMethod.EQUAL_PAYMENT, 87_654_321L, "3.875", 240, true));

        long principalSum = r.schedule().stream().mapToLong(Installment::principalWon).sum();
        long interestSum = r.schedule().stream().mapToLong(Installment::interestWon).sum();
        long paymentSum = r.schedule().stream().mapToLong(Installment::paymentWon).sum();
        // 정확한 유리수 계산(Fraction, 원 단위 HALF_UP)으로 따로 구한 값.
        assertThat(r.firstPaymentWon()).isEqualTo(525_412L);
        assertThat(r.lastPaymentWon()).isEqualTo(525_502L);
        assertThat(r.totalInterestWon()).isEqualTo(38_444_649L);
        assertThat(principalSum).isEqualTo(87_654_321L);
        assertThat(interestSum).isEqualTo(r.totalInterestWon());
        assertThat(paymentSum).isEqualTo(r.totalPaymentWon());
        assertThat(r.schedule().get(r.schedule().size() - 1).remainingBalanceWon()).isZero();
    }

    @Test
    void 이자의_반올림_경계에서도_월_이율을_먼저_자르지_않아_독립_계산과_원_단위까지_같다() {
        // 1억·4%의 잔액 중에는 이자가 정확히 .5원이 되는 회차가 있다. 정확한 몫에서 반올림해야 총이자가 같다.
        RepaymentEstimateResponse r = service.estimate(
                request(RepaymentMethod.EQUAL_PAYMENT, 100_000_000L, "4", 360, true));

        assertThat(r.totalInterestWon()).isEqualTo(71_869_605L);
        assertThat(r.schedule().stream().mapToLong(Installment::interestWon).sum()).isEqualTo(71_869_605L);
    }

    @Test
    void 이자_0퍼센트는_원금을_개월_수로_나눈_상환이고_이자가_없다() {
        RepaymentEstimateResponse r = service.estimate(
                request(RepaymentMethod.EQUAL_PAYMENT, 12_000_000L, "0", 12, true));

        assertThat(r.firstPaymentWon()).isEqualTo(1_000_000L);
        assertThat(r.totalInterestWon()).isZero();
        assertThat(r.totalPaymentWon()).isEqualTo(12_000_000L);
    }

    @Test
    void 최소_기간_1개월은_원금과_한_달_이자를_한_번에_갚는다() {
        RepaymentEstimateResponse r = service.estimate(
                request(RepaymentMethod.EQUAL_PAYMENT, 10_000_000L, "6", 1, true));

        assertThat(r.schedule()).hasSize(1);
        assertThat(r.firstPaymentWon()).isEqualTo(10_050_000L);
        assertThat(r.lastPaymentWon()).isEqualTo(10_050_000L);
        assertThat(r.totalInterestWon()).isEqualTo(50_000L);
    }

    @Test
    void 최대_경계_600개월과_큰_원금도_정확히_합산한다() {
        RepaymentEstimateResponse r = service.estimate(request(
                RepaymentMethod.EQUAL_PAYMENT, RepaymentEstimateRequest.MAX_PRINCIPAL_WON, "100", 600, true));

        assertThat(r.schedule()).hasSize(600);
        assertThat(r.schedule().stream().mapToLong(Installment::principalWon).sum())
                .isEqualTo(RepaymentEstimateRequest.MAX_PRINCIPAL_WON);
        assertThat(r.totalPaymentWon()).isEqualTo(r.principalWon() + r.totalInterestWon());
    }

    @Test
    void 한도는_제공하지_않고_승인_보장_문구가_없다는_안내를_돌려준다() {
        RepaymentEstimateResponse r = service.estimate(
                request(RepaymentMethod.EQUAL_PRINCIPAL, 50_000_000L, "3", 60, false));

        assertThat(r.limit().available()).isFalse();
        assertThat(r.limit().reason()).isEqualTo("LIMIT_RULES_NOT_VERIFIED");
        assertThat(r.notices().approvalNotGuaranteed()).isTrue();
        assertThat(r.notices().feesAndInsuranceIncluded()).isFalse();
    }

    @Test
    void 요청_문자열은_입력_금액을_노출하지_않는다() {
        assertThat(request(RepaymentMethod.EQUAL_PAYMENT, 123_456_789L, "3.21", 12, false).toString())
                .doesNotContain("123456789").doesNotContain("3.21");
    }
}
