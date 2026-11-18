package com.ssafy.ssabangpalbang.apartment.service;

import com.ssafy.ssabangpalbang.apartment.dto.response.TransactionDataStatus;
import com.ssafy.ssabangpalbang.apartment.repository.TransactionDataStatusQueryRepository.MonthOutcome;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionDataStatusServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 10, 23, 12, 0, 0, 0, ZoneOffset.ofHours(9));
    private static final LocalDate LATEST = LocalDate.of(2026, 10, 20);

    @Test
    void 대상_기간이_모두_최근에_성공하면_UP_TO_DATE다() {
        TransactionDataStatus status = summarize(List.of(
                done("202609", NOW.minusHours(8)),
                done("202610", NOW.minusHours(8))
        ));

        assertThat(status.status()).isEqualTo("UP_TO_DATE");
        assertThat(status.latestDealDate()).isEqualTo(LATEST);
        assertThat(status.lastSucceededAt()).isEqualTo(NOW.minusHours(8));
        assertThat(status.failedYms()).isEmpty();
        assertThat(status.missingYms()).isEmpty();
    }

    @Test
    void 성공_뒤_실패한_재실행은_마지막_성공_시각을_바꾸지_않고_FAILED다() {
        TransactionDataStatus status = summarize(List.of(
                done("202609", NOW.minusHours(30)),
                new MonthOutcome("202610", NOW.minusHours(30), NOW.minusHours(6))
        ));

        assertThat(status.status()).isEqualTo("FAILED");
        assertThat(status.lastSucceededAt()).isEqualTo(NOW.minusHours(30));
        assertThat(status.failedYms()).containsExactly("202610");
        assertThat(status.missingYms()).isEmpty();
    }

    @Test
    void 실패_뒤_같은_기간_재실행이_성공하면_실패로_보지_않는다() {
        TransactionDataStatus status = summarize(List.of(
                done("202609", NOW.minusHours(2)),
                new MonthOutcome("202610", NOW.minusHours(2), NOW.minusHours(5))
        ));

        assertThat(status.status()).isEqualTo("UP_TO_DATE");
        assertThat(status.failedYms()).isEmpty();
    }

    @Test
    void 한_번도_성공하지_못한_계약월이_있으면_PARTIAL이다() {
        TransactionDataStatus status = summarize(List.of(done("202610", NOW.minusHours(2))));

        assertThat(status.status()).isEqualTo("PARTIAL");
        assertThat(status.missingYms()).containsExactly("202609");
    }

    @Test
    void 실패만_있는_계약월은_실패이자_누락이다() {
        TransactionDataStatus status = summarize(List.of(
                done("202609", NOW.minusHours(2)),
                new MonthOutcome("202610", null, NOW.minusHours(1))
        ));

        assertThat(status.status()).isEqualTo("FAILED");
        assertThat(status.failedYms()).containsExactly("202610");
        assertThat(status.missingYms()).containsExactly("202610");
    }

    @Test
    void 마지막_성공이_48시간보다_오래되면_STALE이다() {
        TransactionDataStatus status = summarize(List.of(
                done("202609", NOW.minusHours(49)),
                done("202610", NOW.minusHours(49))
        ));

        assertThat(status.status()).isEqualTo("STALE");
    }

    @Test
    void 실패만_있는_시군구는_NOT_COLLECTED가_아니라_FAILED다() {
        TransactionDataStatus status = summarize(List.of(new MonthOutcome("202610", null, NOW.minusHours(1))));

        assertThat(status.status()).isEqualTo("FAILED");
        assertThat(status.lastSucceededAt()).isNull();
        assertThat(status.failedYms()).containsExactly("202610");
    }

    @Test
    void 대상_기간보다_앞선_계약월의_실패는_보지_않는다() {
        TransactionDataStatus status = summarize(List.of(
                new MonthOutcome("201001", null, NOW.minusHours(1)),
                done("202609", NOW.minusHours(2)),
                done("202610", NOW.minusHours(2))
        ));

        assertThat(status.status()).isEqualTo("UP_TO_DATE");
        assertThat(status.failedYms()).isEmpty();
    }

    @Test
    void 대상_기간보다_뒤의_실패는_FAILED다() {
        TransactionDataStatus status = summarize(List.of(
                done("202609", NOW.minusHours(2)),
                done("202610", NOW.minusHours(2)),
                new MonthOutcome("202611", null, NOW.minusHours(1))
        ));

        assertThat(status.status()).isEqualTo("FAILED");
        assertThat(status.failedYms()).containsExactly("202611");
    }

    @Test
    void 성공_원장이_없으면_NOT_COLLECTED다() {
        TransactionDataStatus status = TransactionDataStatusService.summarize(
                LATEST, null, null, List.of(), 0, NOW);

        assertThat(status.status()).isEqualTo("NOT_COLLECTED");
        assertThat(status.latestDealDate()).isEqualTo(LATEST);
        assertThat(status.lastSucceededAt()).isNull();
        assertThat(status.missingYms()).isEmpty();
    }

    @Test
    void 대상_기간은_연도를_넘어도_빠짐없이_센다() {
        TransactionDataStatus status = TransactionDataStatusService.summarize(
                LATEST, "202611", "202702", List.of(done("202612", NOW)), 3, NOW);

        assertThat(status.missingYms()).containsExactly("202611", "202701", "202702");
        assertThat(status.pendingGapCount()).isEqualTo(3);
    }

    private static TransactionDataStatus summarize(List<MonthOutcome> outcomes) {
        return TransactionDataStatusService.summarize(LATEST, "202609", "202610", outcomes, 0, NOW);
    }

    private static MonthOutcome done(String dealYm, OffsetDateTime finishedAt) {
        return new MonthOutcome(dealYm, finishedAt, null);
    }
}
