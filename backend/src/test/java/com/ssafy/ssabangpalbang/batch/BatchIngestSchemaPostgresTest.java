package com.ssafy.ssabangpalbang.batch;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * S15P31F104-157 V38(적재 원장·결손·수동 규칙)·V39(Spring Batch 메타) 마이그레이션 검증.
 * V37까지 적용한 DB에 기존 데이터를 넣은 뒤 최신까지 올려 보존 여부를 보고, 이후 제약을 검증한다.
 */
@Tag("postgres")
@Testcontainers
class BatchIngestSchemaPostgresTest {

    private static final String FRESH_DATABASE = "batch_ingest_fresh";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;
    private static List<Map<String, Object>> apartmentsBefore;
    private static List<Map<String, Object>> transactionsBefore;

    @BeforeAll
    static void migrateWithExistingData() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);

        flyway(POSTGRES.getJdbcUrl(), "37").migrate();
        seedV37Data();
        apartmentsBefore = loadApartmentRows();
        transactionsBefore = loadTransactionLegacyColumns();

        flyway(POSTGRES.getJdbcUrl(), "latest").migrate();
    }

    @AfterEach
    void cleanupFixture() {
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("UPDATE apartment_transaction SET match_method = NULL");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 'batch-ingest-%'");
    }

    @Test
    void V37_데이터가_있는_DB에_V38_V39를_적용해도_아파트와_실거래가_보존된다() {
        assertThat(appliedVersions()).contains("37", "38", "39");

        assertThat(loadApartmentRows()).containsExactlyElementsOf(apartmentsBefore);
        assertThat(jdbcTemplate.queryForList("SELECT id FROM apartment ORDER BY id", Long.class))
                .containsExactly(10L, 11L);

        assertThat(loadTransactionLegacyColumns()).containsExactlyElementsOf(transactionsBefore);
        assertThat(transactionsBefore).hasSize(3);
        Integer newColumnsFilled = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM apartment_transaction
                WHERE apt_seq IS NOT NULL
                   OR apt_dong IS NOT NULL
                   OR canceled_date IS NOT NULL
                   OR match_method IS NOT NULL
                   OR matcher_version IS NOT NULL
                   OR updated_at IS NULL
                """, Integer.class);
        assertThat(newColumnsFilled).isZero();
    }

    @Test
    void 빈_DB에_전체_마이그레이션하면_업무_테이블과_Batch_메타_테이블이_생성된다() {
        jdbcTemplate.execute("DROP DATABASE IF EXISTS " + FRESH_DATABASE);
        jdbcTemplate.execute("CREATE DATABASE " + FRESH_DATABASE);
        String freshUrl = POSTGRES.getJdbcUrl()
                .replace("/" + POSTGRES.getDatabaseName(), "/" + FRESH_DATABASE);

        flyway(freshUrl, "latest").migrate();

        DriverManagerDataSource freshDataSource = new DriverManagerDataSource(
                freshUrl, POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        freshDataSource.setDriverClassName("org.postgresql.Driver");
        JdbcTemplate fresh = new JdbcTemplate(freshDataSource);
        List<String> tables = fresh.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                """, String.class);
        assertThat(tables).contains(
                "apartment_ingest_task",
                "transaction_ingest_task",
                "ingest_gap",
                "apartment_match_rule",
                "batch_job_instance",
                "batch_job_execution",
                "batch_job_execution_params",
                "batch_job_execution_context",
                "batch_step_execution",
                "batch_step_execution_context"
        );
        List<String> sequences = fresh.queryForList("""
                SELECT sequence_name
                FROM information_schema.sequences
                WHERE sequence_schema = 'public'
                """, String.class);
        assertThat(sequences).contains(
                "batch_job_seq",
                "batch_job_execution_seq",
                "batch_step_execution_seq"
        );
    }

    @Test
    void 신규_인덱스가_정의대로_생성된다() {
        assertThat(indexDefinition("idx_apartment_transaction_apt_seq"))
                .contains("apartment_transaction")
                .contains("(apt_seq)");
        assertThat(indexDefinition("idx_transaction_ingest_task_last_success"))
                .contains("(lawd_code, deal_ym, status, finished_at DESC)");
        assertThat(indexDefinition("uq_ingest_gap_pending"))
                .startsWith("CREATE UNIQUE INDEX")
                .contains("(data_type, gap_key)")
                .contains("WHERE ((status)::text = 'PENDING'::text)");
        assertThat(indexDefinition("idx_ingest_gap_status_type_reason"))
                .contains("(status, data_type, reason_code)");
    }

    @Test
    void 아파트_원장은_같은_run_key와_lawd_code를_거부한다() {
        insertApartmentTask("20261020_001", "11680");

        assertConstraintViolation(
                () -> insertApartmentTask("20261020_001", "11680"),
                "23505",
                "uk_apartment_ingest_task_run_lawd"
        );
        insertApartmentTask("20261020_001", "11650");
    }

    @Test
    void 실거래_원장은_다른_run_key로_같은_지역_월을_재수집할_수_있다() {
        insertTransactionTask("20261020_001", "11680", "202609");

        insertTransactionTask("20261021_001", "11680", "202609");

        assertConstraintViolation(
                () -> insertTransactionTask("20261021_001", "11680", "202609"),
                "23505",
                "uk_transaction_ingest_task_run_lawd_ym"
        );
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM transaction_ingest_task
                WHERE lawd_code = '11680' AND deal_ym = '202609'
                """, Integer.class);
        assertThat(count).isEqualTo(2);
    }

    @Test
    void 원장의_형식_상태_카운터_CHECK가_잘못된_값을_거부한다() {
        assertConstraintViolation(
                () -> insertApartmentTask("2026-10-20", "11680"),
                "23514", "ck_apartment_ingest_task_run_key"
        );
        assertConstraintViolation(
                () -> insertApartmentTask("20261020_001", "1168"),
                "23514", "ck_apartment_ingest_task_lawd_code"
        );
        assertConstraintViolation(
                () -> jdbcTemplate.update("""
                        INSERT INTO apartment_ingest_task (run_key, lawd_code, status)
                        VALUES ('20261020_001', '11680', 'DONE2')
                        """),
                "23514", "ck_apartment_ingest_task_status"
        );
        assertConstraintViolation(
                () -> jdbcTemplate.update("""
                        INSERT INTO apartment_ingest_task (run_key, lawd_code, fetched_count)
                        VALUES ('20261020_001', '11680', -1)
                        """),
                "23514", "ck_apartment_ingest_task_counts"
        );

        assertConstraintViolation(
                () -> insertTransactionTask("20261020_001", "11680", "202613"),
                "23514", "ck_transaction_ingest_task_deal_ym"
        );
        assertConstraintViolation(
                () -> insertTransactionTask("2026-10-20", "11680", "202609"),
                "23514", "ck_transaction_ingest_task_run_key"
        );
        assertConstraintViolation(
                () -> insertTransactionTask("20261020_001", "1168", "202609"),
                "23514", "ck_transaction_ingest_task_lawd_code"
        );
        assertConstraintViolation(
                () -> jdbcTemplate.update("""
                        INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                        VALUES ('20261020_001', '11680', '202609', 'DONE2')
                        """),
                "23514", "ck_transaction_ingest_task_status"
        );
        assertConstraintViolation(
                () -> jdbcTemplate.update("""
                        INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, page_count)
                        VALUES ('20261020_001', '11680', '202609', -1)
                        """),
                "23514", "ck_transaction_ingest_task_counts"
        );
    }

    @Test
    void 같은_결손은_PENDING_1건만_허용하고_해결_후_재발은_허용한다() {
        insertPendingGap("TRANSACTION", "K1");

        assertConstraintViolation(
                () -> insertPendingGap("TRANSACTION", "K1"),
                "23505", "uq_ingest_gap_pending"
        );

        jdbcTemplate.update("""
                UPDATE ingest_gap
                SET status = 'RESOLVED', resolved_at = now(), resolved_by = 'BATCH'
                WHERE data_type = 'TRANSACTION' AND gap_key = 'K1'
                """);
        insertPendingGap("TRANSACTION", "K1");
        insertPendingGap("APARTMENT", "K1");

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE gap_key = 'K1'",
                Integer.class
        );
        assertThat(count).isEqualTo(3);
    }

    @Test
    void 결손_해결_정보와_해결자_형식을_CHECK로_강제한다() {
        assertConstraintViolation(
                () -> insertGap("RESOLVED", "now()", null),
                "23514", "ck_ingest_gap_resolution"
        );
        assertConstraintViolation(
                () -> insertGap("RESOLVED", null, "'BATCH'"),
                "23514", "ck_ingest_gap_resolution"
        );
        assertConstraintViolation(
                () -> insertGap("IGNORED", null, null),
                "23514", "ck_ingest_gap_resolution"
        );
        assertConstraintViolation(
                () -> insertGap("PENDING", "now()", null),
                "23514", "ck_ingest_gap_resolution"
        );
        assertConstraintViolation(
                () -> insertGap("RESOLVED", "now()", "'admin'"),
                "23514", "ck_ingest_gap_resolved_by"
        );
        assertConstraintViolation(
                () -> insertGap("RESOLVED", "now()", "'ADMIN:'"),
                "23514", "ck_ingest_gap_resolved_by"
        );
        assertConstraintViolation(
                () -> insertGap("DONE", "now()", "'BATCH'"),
                "23514", "ck_ingest_gap_status"
        );

        insertGap("RESOLVED", "now()", "'BATCH'");
        insertGap("IGNORED", "now()", "'ADMIN:12'");
    }

    @Test
    void 결손의_data_type과_task_type은_정해진_값만_허용한다() {
        assertConstraintViolation(
                () -> jdbcTemplate.update("""
                        INSERT INTO ingest_gap (data_type, gap_key, payload, reason_code)
                        VALUES ('FOO', 'K2', '{}'::jsonb, 'PARSE_ERROR')
                        """),
                "23514", "ck_ingest_gap_data_type"
        );
        assertConstraintViolation(
                () -> jdbcTemplate.update("""
                        INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                        VALUES ('TRANSACTION', 'FOO', 'K2', '{}'::jsonb, 'PARSE_ERROR')
                        """),
                "23514", "ck_ingest_gap_task_type"
        );

        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, task_type, task_id, gap_key, payload, reason_code)
                VALUES ('TRANSACTION', 'GAP_REPROCESS', 999999, 'K2', '{}'::jsonb, 'PARSE_ERROR')
                """);
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, gap_key, payload, reason_code)
                VALUES ('APARTMENT', 'K3', '{}'::jsonb, 'GEOCODING_FAILED')
                """);
    }

    @Test
    void 수동_매칭_규칙은_aptSeq와_동_조합당_1건이고_아파트_FK만_검증한다() {
        insertMatchRule("11680-4220", "", 10L, null);

        // V40: 살아 있는 규칙(deleted_at IS NULL)끼리만 중복을 막는 부분 UNIQUE 인덱스
        assertConstraintViolation(
                () -> insertMatchRule("11680-4220", "", 11L, null),
                "23505", "uq_apartment_match_rule_active_apt_seq_dong"
        );
        insertMatchRule("11680-4220", "101", 11L, null);
        assertConstraintViolation(
                () -> insertMatchRule("11680-9999", "", 9_999_999L, null),
                "23503", "fk_apartment_match_rule_apartment"
        );
        // created_by는 데모 리셋(TRUNCATE member CASCADE)에 규칙이 지워지지 않도록 FK가 없다.
        Integer memberForeignKeys = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_constraint
                WHERE contype = 'f'
                  AND conrelid = 'apartment_match_rule'::regclass
                  AND confrelid = 'member'::regclass
                """, Integer.class);
        assertThat(memberForeignKeys).isZero();
        insertMatchRule("11680-9998", "", 10L, 9_999_999L);

        jdbcTemplate.update("""
                INSERT INTO member (email, nickname)
                VALUES ('batch-ingest-admin@test.local', 'batch-ingest-admin')
                """);
        Long adminId = jdbcTemplate.queryForObject(
                "SELECT id FROM member WHERE email = 'batch-ingest-admin@test.local'",
                Long.class
        );
        insertMatchRule("11680-4221", "", 10L, adminId);
        jdbcTemplate.update("DELETE FROM member WHERE id = ?", adminId);
        Long remainingCreatedBy = jdbcTemplate.queryForObject(
                "SELECT created_by FROM apartment_match_rule WHERE apt_seq = '11680-4221'",
                Long.class
        );
        assertThat(remainingCreatedBy).isEqualTo(adminId);

        String defaultDong = jdbcTemplate.queryForObject("""
                INSERT INTO apartment_match_rule (apt_seq, apartment_id)
                VALUES ('11680-4222', 10)
                RETURNING apt_dong
                """, String.class);
        assertThat(defaultDong).isEmpty();
    }

    @Test
    void V40_삭제된_규칙은_같은_키로_여러_개_쌓일_수_있고_살아_있는_규칙은_키당_1건이다() {
        assertThat(appliedVersions()).contains("40");
        insertMatchRule("11680-4230", "", 10L, null);
        jdbcTemplate.update("UPDATE apartment_match_rule SET deleted_at = now() WHERE apt_seq = '11680-4230'");
        insertMatchRule("11680-4230", "", 10L, null);
        jdbcTemplate.update("""
                UPDATE apartment_match_rule SET deleted_at = now()
                WHERE apt_seq = '11680-4230' AND deleted_at IS NULL
                """);
        insertMatchRule("11680-4230", "", 11L, null);

        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM apartment_match_rule WHERE apt_seq = '11680-4230' AND deleted_at IS NOT NULL
                """, Integer.class)).isEqualTo(2);
        assertConstraintViolation(
                () -> insertMatchRule("11680-4230", "", 10L, null),
                "23505", "uq_apartment_match_rule_active_apt_seq_dong"
        );
        assertThat(indexDefinition("uq_apartment_match_rule_active_apt_seq_dong"))
                .startsWith("CREATE UNIQUE INDEX")
                .contains("(apt_seq, apt_dong)")
                .contains("WHERE (deleted_at IS NULL)");
        Integer oldUnique = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM pg_constraint WHERE conname = 'uk_apartment_match_rule_apt_seq_dong'
                """, Integer.class);
        assertThat(oldUnique).as("V38 UNIQUE 제약은 V40에서 내렸다").isZero();
    }

    @Test
    void 실거래_match_method는_정해진_값과_NULL만_허용한다() {
        assertConstraintViolation(
                () -> jdbcTemplate.update(
                        "UPDATE apartment_transaction SET match_method = 'FOO' WHERE id = 101"
                ),
                "23514", "ck_apartment_transaction_match_method"
        );

        for (String method : List.of("MANUAL_RULE", "ROAD_ADDRESS", "NAME", "NAME_PARTIAL")) {
            int updated = jdbcTemplate.update(
                    "UPDATE apartment_transaction SET match_method = ? WHERE id = 101",
                    method
            );
            assertThat(updated).isEqualTo(1);
        }
        jdbcTemplate.update("UPDATE apartment_transaction SET match_method = NULL WHERE id = 101");
    }

    private static Flyway flyway(String jdbcUrl, String target) {
        return Flyway.configure()
                .dataSource(jdbcUrl, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private static void seedV37Data() {
        jdbcTemplate.update("""
                INSERT INTO apartment (
                    id, complex_code, name, address, district_code, district_name,
                    dong_name, legal_dong_code, longitude, latitude, household_count,
                    completion_year_month, parking_space_count, created_at, updated_at
                ) VALUES
                    (10, 'A10000001', '보존아파트1', '서울특별시 강남구 역삼로 314', '11680', '강남구',
                     '역삼동', '1168010100', 127.0365, 37.4979, 500,
                     '2005-03', 600, TIMESTAMPTZ '2026-01-01 09:00:00+09', TIMESTAMPTZ '2026-02-01 09:00:00+09'),
                    (11, 'A10000002', '보존아파트2', NULL, NULL, NULL,
                     NULL, NULL, 127.0400, 37.5000, NULL,
                     NULL, NULL, TIMESTAMPTZ '2026-01-02 09:00:00+09', TIMESTAMPTZ '2026-02-02 09:00:00+09')
                """);
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (
                    id, apartment_id, deal_date, exclusive_area, price, floor,
                    is_canceled, dedup_key, collected_at
                ) VALUES
                    (101, 10, DATE '2026-09-15', 84.97, 125000, 12, FALSE,
                     '11680|10100|11680-4220|2026-09-15|84.97|12|125000',
                     TIMESTAMPTZ '2026-10-01 03:00:00+09'),
                    (102, 10, DATE '2026-09-15', 84.97, 124000, 12, TRUE,
                     '11680|10100|11680-4220|2026-09-15|84.97|12|124000',
                     TIMESTAMPTZ '2026-10-01 03:00:00+09'),
                    (103, 11, DATE '2026-08-01', NULL, NULL, NULL, FALSE,
                     '11680|10100|11680-4300|2026-08-01|||',
                     TIMESTAMPTZ '2026-10-02 03:00:00+09')
                """);
    }

    // V37 시점 컬럼만 비교한다. 이후 마이그레이션(V69 source 등)이 추가한 컬럼은 보존 대상이 아니다.
    private static List<Map<String, Object>> loadApartmentRows() {
        return jdbcTemplate.queryForList("""
                SELECT id, complex_code, name, address, district_code, district_name, dong_name,
                       legal_dong_code, longitude, latitude, household_count, completion_year_month,
                       parking_space_count, created_at, updated_at
                FROM apartment
                ORDER BY id
                """);
    }

    private static List<Map<String, Object>> loadTransactionLegacyColumns() {
        return jdbcTemplate.queryForList("""
                SELECT id, apartment_id, deal_date, exclusive_area, price, floor,
                       is_canceled, dedup_key, collected_at
                FROM apartment_transaction
                ORDER BY id
                """);
    }

    private List<String> appliedVersions() {
        return jdbcTemplate.queryForList("""
                SELECT version FROM flyway_schema_history
                WHERE success = TRUE AND version IS NOT NULL
                """, String.class);
    }

    private String indexDefinition(String indexName) {
        return jdbcTemplate.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = 'public' AND indexname = ?
                """, String.class, indexName);
    }

    private void insertApartmentTask(String runKey, String lawdCode) {
        jdbcTemplate.update(
                "INSERT INTO apartment_ingest_task (run_key, lawd_code) VALUES (?, ?)",
                runKey, lawdCode
        );
    }

    private void insertTransactionTask(String runKey, String lawdCode, String dealYm) {
        jdbcTemplate.update(
                "INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym) VALUES (?, ?, ?)",
                runKey, lawdCode, dealYm
        );
    }

    private void insertPendingGap(String dataType, String gapKey) {
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES (?, 'TRANSACTION_INGEST', ?, '{"aptNm":"테스트"}'::jsonb, 'APARTMENT_NOT_FOUND')
                """, dataType, gapKey);
    }

    // resolvedAtSql·resolvedBySql은 테스트 내부 상수(SQL 리터럴)만 받는다.
    private void insertGap(String status, String resolvedAtSql, String resolvedBySql) {
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (
                    data_type, gap_key, payload, reason_code, status, resolved_at, resolved_by
                ) VALUES ('TRANSACTION', 'RAW:' || md5(random()::text), '{}'::jsonb,
                          'INVALID_FIELD', ?, %s, %s)
                """.formatted(
                resolvedAtSql == null ? "NULL" : resolvedAtSql,
                resolvedBySql == null ? "NULL" : resolvedBySql
        ), status);
    }

    private void insertMatchRule(String aptSeq, String aptDong, Long apartmentId, Long createdBy) {
        jdbcTemplate.update("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, created_by)
                VALUES (?, ?, ?, ?)
                """, aptSeq, aptDong, apartmentId, createdBy);
    }

    private void assertConstraintViolation(
            ThrowingCallable action,
            String expectedSqlState,
            String expectedConstraint
    ) {
        Throwable thrown = catchThrowable(action);
        assertThat(thrown)
                .as("%s 위반이 발생해야 한다", expectedConstraint)
                .isInstanceOf(DataIntegrityViolationException.class);
        SQLException sqlException = findSqlException(thrown);
        assertThat(sqlException == null)
                .as("PostgreSQL exception for %s", expectedConstraint)
                .isFalse();
        assertThat(sqlException.getSQLState()).isEqualTo(expectedSqlState);
        assertThat(sqlException.getMessage()).containsIgnoringCase(expectedConstraint);
    }

    private SQLException findSqlException(Throwable thrown) {
        Throwable current = thrown;
        while (current != null) {
            if (current instanceof SQLException sqlException) {
                return sqlException;
            }
            current = current.getCause();
        }
        return null;
    }
}
