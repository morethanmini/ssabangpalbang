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
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * {@code transactionSyncJob} 파라미터 검증. {@code runKey}(yyyyMMdd_NNN), {@code fromYm}·{@code toYm}(yyyyMM),
 * {@code fromYm ≤ toYm}, {@code toYm ≤ 현재 월(Asia/Seoul)}, {@code fromYm ≥ 200601}, 기간 ≤ {@code maxMonths}.
 * 선택 파라미터 {@code lawdCodes}(S15P31F104-207 재수집)는 있으면 쉼표로 구분한 5자리 숫자 1개 이상이어야 한다.
 * 없으면 {@code batch.ingest.lawd-codes} 전체를 수집한다.
 */
public class TransactionSyncJobParametersValidator implements JobParametersValidator {

    public static final String FROM_YM_PARAMETER = "fromYm";
    public static final String TO_YM_PARAMETER = "toYm";
    /** 선택 identifying 파라미터(207). 쉼표로 구분한 시군구 코드 5자리, 예: {@code 11680,11650} */
    public static final String LAWD_CODES_PARAMETER = "lawdCodes";

    static final YearMonth MIN_YEAR_MONTH = YearMonth.of(2006, 1);

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String RUN_KEY_PATTERN = "\\d{8}_\\d{3}";
    private static final String YEAR_MONTH_PATTERN = "\\d{4}(0[1-9]|1[0-2])";
    private static final String LAWD_CODES_PATTERN = "\\d{5}(,\\d{5})*";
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
        String lawdCodes = parameters.getString(LAWD_CODES_PARAMETER);
        if (lawdCodes != null && !lawdCodes.matches(LAWD_CODES_PATTERN)) {
            throw new JobParametersInvalidException("lawdCodes는 쉼표로 구분한 5자리 숫자여야 합니다.");
        }
    }

    /**
     * {@code lawdCodes} 파라미터 값 → 시군구 코드 목록(중복 제거, 입력 순서). 값이 없으면 null(설정 전체를 쓴다).
     *
     * @throws IllegalArgumentException 형식이 다를 때
     */
    public static List<String> parseLawdCodes(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!value.matches(LAWD_CODES_PATTERN)) {
            throw new IllegalArgumentException("lawdCodes는 쉼표로 구분한 5자리 숫자여야 합니다: " + value);
        }
        return List.copyOf(new LinkedHashSet<>(Arrays.asList(value.split(","))));
    }

    /** 시군구 코드 목록 → {@code lawdCodes} 파라미터 값(쉼표 구분). */
    public static String formatLawdCodes(List<String> lawdCodes) {
        return String.join(",", lawdCodes);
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
