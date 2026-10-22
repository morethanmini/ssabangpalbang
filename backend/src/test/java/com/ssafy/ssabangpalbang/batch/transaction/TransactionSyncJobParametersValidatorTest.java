package com.ssafy.ssabangpalbang.batch.transaction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.JobParametersInvalidException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionSyncJobParametersValidatorTest {

    // 2026-09-30T15:30Z = 2026-10-01 00:30 Asia/Seoul. UTC로는 아직 9월이지만 서울 기준 현재 월은 10월이다.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-30T15:30:00Z"), ZoneOffset.UTC);

    private final TransactionSyncJobParametersValidator validator = new TransactionSyncJobParametersValidator(CLOCK, 240);

    @Test
    void 정상_파라미터는_통과한다() {
        assertThatCode(() -> validator.validate(parameters("20261001_001", "202107", "202609")))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(parameters("20261001_001", "202610", "202610")))
                .as("현재 월은 Asia/Seoul 기준")
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(parameters("20261001_001", "200601", "200601")))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({
            "20261001_001, 202610, 202601",
            "20261001_001, 202611, 202611",
            "20261001_001, 200512, 200601",
            "20261001_001, 2026-01, 202601",
            "20261001_001, 202613, 202613",
            "20261001_001, 202600, 202601",
            "2026-10-01, 202601, 202601",
            "20261001_01, 202601, 202601"
    })
    void 형식_순서_미래_월_하한을_어기면_거부한다(String runKey, String fromYm, String toYm) {
        assertThatThrownBy(() -> validator.validate(parameters(runKey, fromYm, toYm)))
                .isInstanceOf(JobParametersInvalidException.class);
    }

    @Test
    void 기간이_max_months를_넘으면_거부한다() {
        // 200610~202609 = 240개월(통과), 200609~202609 = 241개월(거부)
        assertThatCode(() -> validator.validate(parameters("20261001_001", "200610", "202609")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> validator.validate(parameters("20261001_001", "200609", "202609")))
                .isInstanceOf(JobParametersInvalidException.class)
                .hasMessageContaining("240");
    }

    @Test
    void 파라미터가_없으면_거부한다() {
        assertThatThrownBy(() -> validator.validate(new JobParameters()))
                .isInstanceOf(JobParametersInvalidException.class);
        assertThatThrownBy(() -> validator.validate(
                new JobParametersBuilder().addString("runKey", "20261001_001").toJobParameters()
        )).isInstanceOf(JobParametersInvalidException.class);
    }

    private static JobParameters parameters(String runKey, String fromYm, String toYm) {
        return new JobParametersBuilder()
                .addString("runKey", runKey)
                .addString("fromYm", fromYm)
                .addString("toYm", toYm)
                .toJobParameters();
    }
}
