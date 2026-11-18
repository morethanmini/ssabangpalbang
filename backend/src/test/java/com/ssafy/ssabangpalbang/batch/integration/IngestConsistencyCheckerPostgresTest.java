package com.ssafy.ssabangpalbang.batch.integration;

import com.ssafy.ssabangpalbang.batch.integration.IngestConsistencyChecker.Violation;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-164 정합성 점검 SQL이 실제로 위반을 잡는지 확인한다(인수 조건 3). 불변식마다 일부러 깬 데이터를 넣고 해당
 * 쿼리만 위반 행을 돌려주는지 본다. 부분 UNIQUE(I6)·FK(I8)가 막는 위반은 테스트 안에서 제약을 잠시 내렸다가 같은 정의로
 * 되살린다. Spring 컨텍스트 없이 Flyway(V40까지)만 적용한다. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class IngestConsistencyCheckerPostgresTest {

    private static final String RUN_KEY = "20991231_001";
    private static final AtomicLong META_ID = new AtomicLong(9_164_000L);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;

    private IngestConsistencyChecker checker;
    private long apartmentId;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void setUp() {
        checker = new IngestConsistencyChecker(jdbcTemplate);
        apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, address, district_code, longitude, latitude)
                VALUES ('T164C-1', '백육십사점검단지', '서울특별시 강남구 백육십사점검로 1', '11680', 127.03, 37.50)
                RETURNING id
                """, Long.class);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T164C%' OR apt_seq IS NULL");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T164C%'");
        jdbcTemplate.update("DELETE FROM batch_step_execution");
        jdbcTemplate.update("DELETE FROM batch_job_execution_params");
        jdbcTemplate.update("DELETE FROM batch_job_execution");
        jdbcTemplate.update("DELETE FROM batch_job_instance");
    }

    @Test
    void 정합한_데이터에서는_모든_점검이_0행이다() {
        long execution = jobExecution("transactionSyncJob", "COMPLETED",
                Map.of("transactionSyncWorkerStep:11680_202609", "COMPLETED"));
        transactionTask("11680", "202609", "DONE", execution, 10, 8, 7, 1, 2);
        long apartmentExecution = jobExecution("apartmentSyncJob", "FAILED",
                Map.of("apartmentSyncWorkerStep:lawd-11680", "FAILED"));
        apartmentTask("11680", "FAILED", apartmentExecution, 0, 0, 0, 0);
        long transactionId = transaction("T164C-1|2026-09-15|84.96|12|101", "ROAD_ADDRESS", apartmentId);
        pendingGap("T164C-U|2026-09-15|59.90|7|");
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, gap_key, payload, reason_code, status, resolved_at, resolved_by)
                VALUES ('TRANSACTION', 'T164C-1|2026-09-15|84.96|12|101', '{}'::jsonb, 'APARTMENT_NOT_FOUND',
                        'RESOLVED', now(), 'BATCH')
                """);

        assertThat(checker.check()).as("transaction id=%d", transactionId).isEmpty();
    }

    @Test
    void I1_실거래_원장_DONE의_카운터_관계가_깨지면_잡는다() {
        long execution = jobExecution("transactionSyncJob", "COMPLETED", Map.of(
                "transactionSyncWorkerStep:11680_202608", "COMPLETED",
                "transactionSyncWorkerStep:11680_202609", "COMPLETED"
        ));
        // fetched ≠ matched + gap
        long brokenSum = transactionTask("11680", "202608", "DONE", execution, 10, 7, 7, 0, 2);
        // matched < inserted + updated
        long brokenMatched = transactionTask("11680", "202609", "DONE", execution, 5, 3, 2, 2, 2);
        // FAILED 원장은 카운터 관계를 보지 않는다(마지막 실행이 중간에 끝났다)
        transactionTask("11650", "202609", "FAILED", execution, 10, 1, 0, 0, 0);

        assertThat(checker.violationsOf("I1")).extracting(Violation::subject)
                .hasSize(2)
                .anySatisfy(subject -> assertThat(subject).contains("id=" + brokenSum + " "))
                .anySatisfy(subject -> assertThat(subject).contains("id=" + brokenMatched + " "));
    }

    @Test
    void I1_제외_건수까지_더해_fetched와_같으면_정상이고_다르면_잡는다() {
        // S15P31F104-207: fetched = matched + gap + excluded
        long execution = jobExecution("transactionSyncJob", "COMPLETED", Map.of(
                "transactionSyncWorkerStep:11680_202608", "COMPLETED",
                "transactionSyncWorkerStep:11680_202609", "COMPLETED"
        ));
        long consistent = transactionTask("11680", "202608", "DONE", execution, 10, 7, 7, 0, 2);
        jdbcTemplate.update("UPDATE transaction_ingest_task SET excluded_count = 1 WHERE id = ?", consistent);
        long broken = transactionTask("11680", "202609", "DONE", execution, 10, 7, 7, 0, 3);
        jdbcTemplate.update("UPDATE transaction_ingest_task SET excluded_count = 1 WHERE id = ?", broken);

        assertThat(checker.violationsOf("I1")).singleElement()
                .satisfies(violation -> {
                    assertThat(violation.subject()).contains("id=" + broken + " ");
                    assertThat(violation.detail()).contains("excluded=1");
                });
    }

    @Test
    void I10_I11_살아_있는_제외_규칙_범위의_PENDING_결손과_저장_거래를_잡고_지운_규칙은_보지_않는다() {
        String dedupKey = "T164C-1|2026-09-15|84.96|12|101";
        transaction(dedupKey, "ROAD_ADDRESS", apartmentId);
        long pending = jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', 'T164C-X|2026-09-15|84.96|3|',
                        '{"aptSeq":"T164C-X"}'::jsonb, 'APARTMENT_NOT_FOUND')
                RETURNING id
                """, Long.class);
        jdbcTemplate.update("""
                INSERT INTO ingest_exclusion_rule (scope, apt_seq, apt_dong, reason, created_by)
                VALUES ('COMPLEX', 'T164C-X', '', '점검', 'ADMIN:0'),
                       ('COMPLEX', 'T164C-1', '101', '점검', 'ADMIN:0')
                """);
        jdbcTemplate.update("""
                INSERT INTO ingest_exclusion_rule (scope, gap_key, reason, created_by, deleted_at, deleted_by)
                VALUES ('TRANSACTION', 'T164C-X|2026-09-15|84.96|3|', '지운 규칙', 'ADMIN:0', now(), 'ADMIN:0')
                """);
        try {
            assertThat(checker.violationsOf("I10")).singleElement()
                    .satisfies(violation -> assertThat(violation.subject()).contains("id=" + pending + " "));
            assertThat(checker.violationsOf("I11")).singleElement()
                    .satisfies(violation -> assertThat(violation.subject()).contains("dedup_key=" + dedupKey));
            assertThat(checker.info("INFO1")).singleElement()
                    .satisfies(row -> assertThat(row.detail()).contains("1건"));

            jdbcTemplate.update("UPDATE ingest_exclusion_rule SET deleted_at = now(), deleted_by = 'ADMIN:0'"
                    + " WHERE deleted_at IS NULL");
            assertThat(checker.violationsOf("I10")).isEmpty();
            assertThat(checker.violationsOf("I11")).isEmpty();
        } finally {
            jdbcTemplate.update("DELETE FROM ingest_gap");
            jdbcTemplate.update("DELETE FROM ingest_exclusion_rule");
        }
    }

    @Test
    void I12_부분일치_저장_거래를_요약_1행으로_잡는다() {
        transaction("T164C-P1|2026-09-15|84.96|3|101", "NAME_PARTIAL", apartmentId);
        transaction("T164C-P1|2026-09-15|84.96|4|101", "NAME_PARTIAL", apartmentId);
        transaction("T164C-P1|2026-09-15|84.96|5|101", "ROAD_ADDRESS", apartmentId);

        assertThat(checker.violationsOf("I12")).singleElement()
                .satisfies(violation -> assertThat(violation.detail()).contains("2건"));

        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE match_method = 'NAME_PARTIAL'");
        assertThat(checker.violationsOf("I12")).isEmpty();
    }

    @Test
    void I2_아파트_원장_DONE의_fetched가_합보다_작으면_잡는다() {
        long execution = jobExecution("apartmentSyncJob", "COMPLETED",
                Map.of("apartmentSyncWorkerStep:lawd-11680", "COMPLETED"));
        long broken = apartmentTask("11680", "DONE", execution, 2, 1, 1, 1);

        assertThat(checker.violationsOf("I2")).singleElement()
                .satisfies(violation -> assertThat(violation.subject()).contains("id=" + broken + " "));
        assertThat(checker.violationsOf("I1")).isEmpty();
    }

    @Test
    void I3_원장_상태와_마지막_Worker_Step_상태가_다르면_잡고_메타가_정리된_원장은_건너뛴다() {
        // 첫 실행에서 실패, 재시작에서 완료: 마지막 Step 기준이라 DONE 원장은 정상이다.
        long failedRun = jobExecution("transactionSyncJob", "FAILED",
                Map.of("transactionSyncWorkerStep:11680_202609", "FAILED"));
        long restartedRun = jobExecution("transactionSyncJob", "COMPLETED",
                Map.of("transactionSyncWorkerStep:11680_202609", "COMPLETED"));
        transactionTask("11680", "202609", "DONE", restartedRun, 1, 1, 1, 0, 0);
        // 원장 DONE인데 마지막 Step이 FAILED
        long doneButFailed = transactionTask("11650", "202609", "DONE", failedRun, 0, 0, 0, 0, 0);
        jdbcTemplate.update("""
                INSERT INTO batch_step_execution (step_execution_id, version, step_name, job_execution_id, create_time, status)
                VALUES (?, 1, 'transactionSyncWorkerStep:11650_202609', ?, now(), 'FAILED')
                """, META_ID.incrementAndGet(), failedRun);
        // 원장 FAILED인데 그 Partition의 Step 실행이 없음(실행 메타는 있음)
        long failedWithoutStep = transactionTask("11680", "202608", "FAILED", failedRun, 0, 0, 0, 0, 0);
        // 아파트 원장 FAILED인데 마지막 Step이 COMPLETED
        long apartmentRun = jobExecution("apartmentSyncJob", "COMPLETED",
                Map.of("apartmentSyncWorkerStep:lawd-11680", "COMPLETED"));
        long apartmentMismatch = apartmentTask("11680", "FAILED", apartmentRun, 0, 0, 0, 0);
        // Batch 메타가 정리된 실행(job_execution_id 없음)의 원장은 비교하지 않는다
        transactionTask("11500", "202609", "DONE", 987_654_321L, 0, 0, 0, 0, 0);

        assertThat(checker.violationsOf("I3")).extracting(Violation::subject)
                .hasSize(3)
                .anySatisfy(subject -> assertThat(subject)
                        .startsWith("transaction_ingest_task id=" + doneButFailed + " "))
                .anySatisfy(subject -> assertThat(subject)
                        .startsWith("transaction_ingest_task id=" + failedWithoutStep + " "))
                .anySatisfy(subject -> assertThat(subject)
                        .startsWith("apartment_ingest_task id=" + apartmentMismatch + " "));
    }

    @Test
    void I4_실행_중이_아닌_JobExecution의_RUNNING_원장을_잡는다() {
        long running = jobExecution("transactionSyncJob", "STARTED",
                Map.of("transactionSyncWorkerStep:11680_202609", "STARTED"));
        transactionTask("11680", "202609", "RUNNING", running, 0, 0, 0, 0, 0);
        long finished = jobExecution("apartmentSyncJob", "COMPLETED",
                Map.of("apartmentSyncWorkerStep:lawd-11680", "COMPLETED"));
        long stuck = apartmentTask("11680", "RUNNING", finished, 0, 0, 0, 0);
        long orphan = transactionTask("11650", "202609", "RUNNING", null, 0, 0, 0, 0, 0);

        assertThat(checker.violationsOf("I4")).extracting(Violation::subject)
                .hasSize(2)
                .anySatisfy(subject -> assertThat(subject).startsWith("apartment_ingest_task id=" + stuck + " "))
                .anySatisfy(subject -> assertThat(subject).startsWith("transaction_ingest_task id=" + orphan + " "));
    }

    @Test
    void I5_저장된_dedup_key의_PENDING_실거래_결손을_잡고_아파트_결손은_보지_않는다() {
        String dedupKey = "T164C-1|2026-09-15|84.96|12|101";
        transaction(dedupKey, "ROAD_ADDRESS", apartmentId);
        long pending = pendingGap(dedupKey);
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, gap_key, payload, reason_code)
                VALUES ('APARTMENT', ?, '{}'::jsonb, 'GEOCODING_FAILED')
                """, dedupKey);

        assertThat(checker.violationsOf("I5")).singleElement()
                .satisfies(violation -> assertThat(violation.subject()).contains("id=" + pending + " "));
    }

    @Test
    void I5_저장_행과_같은_키의_PARSE_ERROR_PENDING은_위반이_아니다() {
        // 2026-10-22 사용자 결정 U1: 저장 거래가 재수집에서 같은 키로 PARSE_ERROR만 오면 행·결손을 모두 유지한다.
        String dedupKey = "T164C-1|2026-09-15|84.96|12|101";
        transaction(dedupKey, "ROAD_ADDRESS", apartmentId);
        pendingGap(dedupKey, "PARSE_ERROR");

        assertThat(checker.violationsOf("I5")).isEmpty();
    }

    @Test
    void I5_저장_행과_같은_키의_APARTMENT_NOT_FOUND_PENDING은_여전히_위반이다() {
        String dedupKey = "T164C-1|2026-09-15|84.96|12|101";
        transaction(dedupKey, "ROAD_ADDRESS", apartmentId);
        long pending = pendingGap(dedupKey, "APARTMENT_NOT_FOUND");

        assertThat(checker.violationsOf("I5")).singleElement()
                .satisfies(violation -> assertThat(violation.subject()).contains("id=" + pending + " "))
                .satisfies(violation -> assertThat(violation.detail()).startsWith("reason_code=APARTMENT_NOT_FOUND "));
    }

    @Test
    void I6_같은_결손의_PENDING이_둘이면_잡는다() {
        String indexDefinition = jdbcTemplate.queryForObject(
                "SELECT pg_get_indexdef('uq_ingest_gap_pending'::regclass)", String.class
        );
        jdbcTemplate.execute("DROP INDEX uq_ingest_gap_pending");
        try {
            pendingGap("T164C-DUP|2026-09-15|84.96|12|101");
            pendingGap("T164C-DUP|2026-09-15|84.96|12|101");

            assertThat(checker.violationsOf("I6")).singleElement()
                    .satisfies(violation -> assertThat(violation.detail()).startsWith("pending_rows=2 "));
        } finally {
            jdbcTemplate.update("DELETE FROM ingest_gap");
            jdbcTemplate.execute(indexDefinition);
        }
    }

    @Test
    void I7_match_method나_apt_seq가_없는_실거래를_요약_1행으로_잡는다() {
        transaction("T164C-1|2026-09-15|84.96|12|101", null, apartmentId);
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (apartment_id, deal_date, price, dedup_key, match_method)
                VALUES (?, DATE '2026-09-16', 100000, 'T164C-legacy-key', 'ROAD_ADDRESS')
                """, apartmentId);

        assertThat(checker.violationsOf("I7")).singleElement()
                .satisfies(violation -> assertThat(violation.detail()).contains(" 2건"));
    }

    @Test
    void I8_없는_apartment를_가리키는_실거래를_잡는다() {
        Map<String, Object> foreignKey = jdbcTemplate.queryForMap("""
                SELECT conname, pg_get_constraintdef(oid) AS definition
                FROM pg_constraint
                WHERE conrelid = 'apartment_transaction'::regclass
                  AND contype = 'f'
                  AND confrelid = 'apartment'::regclass
                """);
        String name = (String) foreignKey.get("conname");
        jdbcTemplate.execute("ALTER TABLE apartment_transaction DROP CONSTRAINT " + name);
        try {
            transaction("T164C-9|2026-09-15|84.96|12|101", "ROAD_ADDRESS", 987_654_321L);

            assertThat(checker.violationsOf("I8")).singleElement()
                    .satisfies(violation -> assertThat(violation.detail()).contains(" 1건"));
        } finally {
            jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apartment_id = 987654321");
            jdbcTemplate.execute("ALTER TABLE apartment_transaction ADD CONSTRAINT " + name + " "
                    + foreignKey.get("definition"));
        }
    }

    @Test
    void 불변식_9는_스냅샷과_비교해_사라진_apartment_id를_잡는다() {
        Set<Long> before = checker.apartmentIds();
        long extra = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, address, longitude, latitude)
                VALUES ('T164C-2', '백육십사점검단지2', '서울특별시 강남구 백육십사점검로 2', 127.03, 37.50)
                RETURNING id
                """, Long.class);
        checker.assertApartmentIdsNotReduced("늘어난 경우", before);
        assertThat(checker.apartmentIds()).contains(extra);

        jdbcTemplate.update("DELETE FROM apartment WHERE id = ?", apartmentId);

        assertThatThrownBy(() -> checker.assertApartmentIdsNotReduced("줄어든 경우", before))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("불변식 9");
    }

    // ---------------------------------------------------------------------

    /** Batch 메타(인스턴스·실행·runKey 파라미터·Worker Step)를 직접 넣는다. */
    private long jobExecution(String jobName, String status, Map<String, String> stepStatuses) {
        long instanceId = META_ID.incrementAndGet();
        long executionId = META_ID.incrementAndGet();
        jdbcTemplate.update("""
                INSERT INTO batch_job_instance (job_instance_id, version, job_name, job_key)
                VALUES (?, 0, ?, ?)
                """, instanceId, jobName, "%032d".formatted(instanceId));
        jdbcTemplate.update("""
                INSERT INTO batch_job_execution (job_execution_id, version, job_instance_id, create_time, status)
                VALUES (?, 1, ?, now(), ?)
                """, executionId, instanceId, status);
        jdbcTemplate.update("""
                INSERT INTO batch_job_execution_params (
                    job_execution_id, parameter_name, parameter_type, parameter_value, identifying
                ) VALUES (?, 'runKey', 'java.lang.String', ?, 'Y')
                """, executionId, RUN_KEY);
        for (Map.Entry<String, String> step : stepStatuses.entrySet()) {
            jdbcTemplate.update("""
                    INSERT INTO batch_step_execution (step_execution_id, version, step_name, job_execution_id, create_time, status)
                    VALUES (?, 1, ?, ?, now(), ?)
                    """, META_ID.incrementAndGet(), step.getKey(), executionId, step.getValue());
        }
        return executionId;
    }

    private long transactionTask(
            String lawdCode,
            String dealYm,
            String status,
            Long jobExecutionId,
            int fetched,
            int matched,
            int inserted,
            int updated,
            int gap
    ) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (
                    run_key, lawd_code, deal_ym, job_execution_id, status,
                    fetched_count, matched_count, inserted_count, updated_count, gap_count
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, RUN_KEY, lawdCode, dealYm, jobExecutionId, status,
                fetched, matched, inserted, updated, gap);
    }

    private long apartmentTask(String lawdCode, String status, Long jobExecutionId, int fetched, int inserted,
                               int updated, int gap) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment_ingest_task (
                    run_key, lawd_code, job_execution_id, status, fetched_count, inserted_count, updated_count, gap_count
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, RUN_KEY, lawdCode, jobExecutionId, status, fetched, inserted, updated, gap);
    }

    private long transaction(String dedupKey, String matchMethod, long targetApartmentId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, price, dedup_key, apt_seq, apt_dong, match_method, matcher_version
                ) VALUES (?, DATE '2026-09-15', 100000, ?, ?, '101', ?, 'match-v1')
                RETURNING id
                """, Long.class, targetApartmentId, dedupKey, dedupKey.substring(0, dedupKey.indexOf('|')),
                matchMethod);
    }

    private long pendingGap(String gapKey) {
        return pendingGap(gapKey, "APARTMENT_NOT_FOUND");
    }

    private long pendingGap(String gapKey, String reasonCode) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code, matcher_version)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, '{}'::jsonb, ?, 'match-v1')
                RETURNING id
                """, Long.class, gapKey, reasonCode);
    }
}
