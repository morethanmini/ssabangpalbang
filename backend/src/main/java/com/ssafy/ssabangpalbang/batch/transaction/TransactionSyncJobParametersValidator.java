package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.JobParametersValidator;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * {@code transactionSyncJob} 파라미터 검증. {@code runKey}(yyyyMMdd_NNN), {@code fromYm}·{@code toYm}(yyyyMM),
 * {@code fromYm ≤ toYm}, {@code toYm ≤ 현재 월(Asia/Seoul)}, {@code fromYm ≥ 200601}, 기간 ≤ {@code maxMonths}.
 */
public class TransactionSyncJobParametersValidator implements JobParametersValidator {

    public static final String FROM_YM_PARAMETER = "fromYm";
    public static final String TO_YM_PARAMETER = "toYm";

    static final YearMonth MIN_YEAR_MONTH = YearMonth.of(2006, 1);

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String RUN_KEY_PATTERN = "\\d{8}_\\d{3}";
    private static final String YEAR_MONTH_PATTERN = "\\d{4}(0[1-9]|1[0-2])";
    private static final DateTimeFormatter YEAR_MONTH_FORMAT = DateTimeFormatter.ofPattern("uuuuMM");

    private final Clock clock;
    private final int maxMonths;

    public TransactionSyncJobParametersValidator(Clock clock, int maxMonths) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.maxMonths = maxMonths;
    }

    @Override
    public void validate(JobParameters parameters) throws JobParametersInvalidException {
        String runKey = parameters == null
                ? null : parameters.getString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER);
        if (runKey == null || !runKey.matches(RUN_KEY_PATTERN)) {
            throw new JobParametersInvalidException("runKey(yyyyMMdd_NNN) 파라미터가 필요합니다.");
        }
        YearMonth from = yearMonth(parameters, FROM_YM_PARAMETER);
        YearMonth to = yearMonth(parameters, TO_YM_PARAMETER);
        if (from.isAfter(to)) {
            throw new JobParametersInvalidException("fromYm은 toYm보다 늦을 수 없습니다.");
        }
        if (to.isAfter(YearMonth.now(clock.withZone(SEOUL)))) {
            throw new JobParametersInvalidException("toYm은 현재 월(Asia/Seoul)보다 늦을 수 없습니다.");
        }
        if (from.isBefore(MIN_YEAR_MONTH)) {
            throw new JobParametersInvalidException("fromYm은 200601 이후여야 합니다.");
        }
        long months = ChronoUnit.MONTHS.between(from, to) + 1;
        if (months > maxMonths) {
            throw new JobParametersInvalidException(
                    "기간은 최대 " + maxMonths + "개월입니다(batch.ingest.transaction.max-months)."
            );
        }
    }

    static YearMonth parseYearMonth(String value) {
        if (value == null || !value.matches(YEAR_MONTH_PATTERN)) {
            throw new IllegalArgumentException("yyyyMM 형식이 아닙니다: " + value);
        }
        return YearMonth.parse(value, YEAR_MONTH_FORMAT);
    }

    static String format(YearMonth yearMonth) {
        return yearMonth.format(YEAR_MONTH_FORMAT);
    }

    private static YearMonth yearMonth(JobParameters parameters, String name) throws JobParametersInvalidException {
        String value = parameters.getString(name);
        if (value == null || !value.matches(YEAR_MONTH_PATTERN)) {
            throw new JobParametersInvalidException(name + "(yyyyMM) 파라미터가 필요합니다.");
        }
        return parseYearMonth(value);
    }
}
