package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 새 runKey({@code yyyyMMdd_NNN}, Asia/Seoul 날짜) 생성(S15P31F104-163).
 *
 * <p>그날 두 원장({@code apartment_ingest_task}, {@code transaction_ingest_task})과 Batch 메타
 * ({@code BATCH_JOB_EXECUTION_PARAMS}의 {@code runKey})에서 가장 큰 번호 + 1이다. 원장 행은 Partition이 시작해야 생기고,
 * Partition 전에 실패한 실행은 Batch 메타에만 남으므로 둘 다 본다. 동시 생성은 {@link IngestJobRunner} 잠금 안에서만
 * 호출해 막는다(같은 키를 두 번 내주지 않는다).
 */
@Component
public class RunKeyGenerator {

    static final int MAX_SEQUENCE = 999;

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Pattern RUN_KEY = Pattern.compile("\\d{8}_\\d{3}");

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public RunKeyGenerator(JdbcTemplate jdbcTemplate, Clock clock) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
        this.clock = Objects.requireNonNull(clock);
    }

    /** 오늘(Asia/Seoul) 날짜의 다음 runKey. 그날 999개를 다 썼으면 {@link IllegalStateException}. */
    public String next() {
        return next(LocalDate.now(clock.withZone(SEOUL)));
    }

    String next(LocalDate date) {
        String prefix = date.format(DATE_FORMAT) + "_";
        int sequence = maxSequence(prefix) + 1;
        if (sequence > MAX_SEQUENCE) {
            throw new IllegalStateException("오늘 runKey를 모두 사용했습니다(하루 " + MAX_SEQUENCE + "회까지) · " + prefix);
        }
        return prefix + "%03d".formatted(sequence);
    }

    private int maxSequence(String prefix) {
        String like = prefix + "%";
        List<String> runKeys = jdbcTemplate.queryForList("""
                SELECT run_key FROM apartment_ingest_task WHERE run_key LIKE ?
                UNION
                SELECT run_key FROM transaction_ingest_task WHERE run_key LIKE ?
                UNION
                SELECT PARAMETER_VALUE FROM BATCH_JOB_EXECUTION_PARAMS
                WHERE PARAMETER_NAME = ? AND PARAMETER_VALUE LIKE ?
                """, String.class, like, like, ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER, like);
        // LIKE의 '_'는 한 글자 와일드카드라 접두사를 다시 확인한다.
        return runKeys.stream()
                .filter(Objects::nonNull)
                .filter(runKey -> runKey.startsWith(prefix) && RUN_KEY.matcher(runKey).matches())
                .mapToInt(runKey -> Integer.parseInt(runKey.substring(prefix.length())))
                .max()
                .orElse(0);
    }
}
