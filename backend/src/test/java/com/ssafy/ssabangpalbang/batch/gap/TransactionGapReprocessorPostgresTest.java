package com.ssafy.ssabangpalbang.batch.gap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-161 결손 재처리 인수 조건을 실제 PostgreSQL(Flyway V39까지)에서 검증한다: 해결·재실패·사유 변경·RAW 키·
 * 원자성(묶음 롤백 후 중단)·{@code SKIP LOCKED} 동시성·범위 지정. 공공데이터 API는 쓰지 않는다. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class TransactionGapReprocessorPostgresTest {

    private static final String X = "T161-X";
    private static final String Y = "T161-Y";
    private static final long THIS_JOB = 9_161_001L;
    private static final long OTHER_JOB = 9_161_000L;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbcTemplate;

    private long apartmentA;
    private long apartmentB;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void setUp() {
        apartmentA = apartment("T161-A", "백육십일가단지", "서울특별시 강남구 백육십일로 1");
        apartmentB = apartment("T161-B", "백육십일나단지", "서울특별시 강남구 백육십일로 2");
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task WHERE run_key LIKE '20991231_%'");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T161-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T161-%'");
    }

    @Test
    void 수동_규칙이_생긴_결손은_MANUAL_RULE로_저장되고_RESOLVED_BATCH_나머지는_retry_count가_오른다() {
        long x1 = gap(trade(X, "12"));
        long x2 = gap(trade(X, "13"));
        long y1 = gap(trade(Y, "12"));
        rule(X, apartmentA);

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(3, 2, 1, 0, 0));
        assertThat(transactions(X)).hasSize(2).allSatisfy(row -> {
            assertThat(row.get("apartment_id")).isEqualTo(apartmentA);
            assertThat(row.get("match_method")).isEqualTo("MANUAL_RULE");
            assertThat(row.get("matcher_version")).isEqualTo("match-v1");
            assertThat(row.get("price")).isEqualTo(285_000L);
        });
        assertThat(gapRow(x1)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        assertThat(gapRow(x1).get("resolved_at")).isNotNull();
        assertThat(gapRow(x2)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        Map<String, Object> stillPending = gapRow(y1);
        assertThat(stillPending).containsEntry("status", "PENDING")
                .containsEntry("retry_count", 1)
                .containsEntry("reason_code", "APARTMENT_NOT_FOUND")
                .containsEntry("matcher_version", "match-v1");
        assertThat(stillPending.get("last_retried_at")).isNotNull();
        assertThat(stillPending.get("resolved_at")).isNull();
    }

    @Test
    void 같은_입력으로_다시_돌리면_남은_결손만_대상이고_실거래_행은_늘지_않는다() {
        gap(trade(X, "12"));
        gap(trade(X, "13"));
        long y1 = gap(trade(Y, "12"));
        rule(X, apartmentA);
        reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");
        int transactionsBefore = transactionCount();
        Timestamp firstRetry = (Timestamp) gapRow(y1).get("last_retried_at");

        ReprocessResult second = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(second).isEqualTo(new ReprocessResult(1, 0, 1, 0, 0));
        assertThat(transactionCount()).isEqualTo(transactionsBefore).isEqualTo(2);
        assertThat(gapRow(y1)).containsEntry("retry_count", 2);
        assertThat((Timestamp) gapRow(y1).get("last_retried_at")).isAfter(firstRetry);
    }

    @Test
    void 재매칭_결과_후보가_둘이면_PENDING으로_두고_사유를_AMBIGUOUS_MATCH로_바꾼다() {
        Map<String, String> payload = trade(Y, "12");
        payload.put("roadNm", "백육십일중복로");
        payload.put("roadNmBonbun", "00007");
        long id = gap(payload);
        apartment("T161-C", "중복가", "서울특별시 강남구 백육십일중복로 7");
        apartment("T161-D", "중복나", "서울특별시 강남구 백육십일중복로 7");

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(1, 0, 1, 0, 0));
        assertThat(gapRow(id)).containsEntry("status", "PENDING")
                .containsEntry("reason_code", "AMBIGUOUS_MATCH")
                .containsEntry("retry_count", 1);
        assertThat((String) gapRow(id).get("reason_detail")).contains("stage=");
    }

    @Test
    void 계약일이_없는_INVALID_FIELD_결손은_다시_실패하고_gap_key와_payload는_그대로다() {
        Map<String, String> payload = trade(X, "12");
        payload.remove("dealDay");
        String rawKey = RawGapKey.of(payload);
        long id = insertGap(rawKey, payload, "INVALID_FIELD", null);
        rule(X, apartmentA);
        Map<String, Object> before = gapRow(id);

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(1, 0, 1, 0, 0));
        Map<String, Object> after = gapRow(id);
        assertThat(after).containsEntry("status", "PENDING")
                .containsEntry("reason_code", "INVALID_FIELD")
                .containsEntry("retry_count", 1)
                .containsEntry("matcher_version", null)
                .containsEntry("gap_key", rawKey);
        assertThat(after.get("payload")).isEqualTo(before.get("payload"));
        assertThat(after.get("last_seen_at")).isEqualTo(before.get("last_seen_at"));
        assertThat(after.get("task_type")).isEqualTo(before.get("task_type"));
        assertThat(transactionCount()).isZero();
    }

    @Test
    void 같은_dedup_key_실거래가_이미_있으면_행을_늘리지_않고_결손만_RESOLVED된다() {
        Map<String, String> payload = trade(X, "12");
        long id = gap(payload);
        rule(X, apartmentA);
        reprocessor(500).reprocess(ReprocessScope.byGapIds(List.of(id)), "BATCH");
        Map<String, Object> stored = transactions(X).get(0);
        long again = gap(payload);

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(1, 1, 0, 0, 0));
        assertThat(transactions(X)).singleElement().isEqualTo(stored);
        assertThat(gapRow(again)).containsEntry("status", "RESOLVED");
    }

    @Test
    void RAW_키_결손도_정규화가_되면_새_dedup_key로_저장하고_id로_해결한다() {
        // 이전 정규화 규칙에서 키를 만들지 못해 RAW 키로 남은 결손(지금 규칙으로는 키 계산 가능)
        Map<String, String> payload = trade(X, "12");
        String rawKey = RawGapKey.of(payload);
        long id = insertGap(rawKey, payload, "INVALID_FIELD", null);
        rule(X, apartmentA);

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(1, 1, 0, 0, 0));
        assertThat(transactions(X)).singleElement()
                .satisfies(row -> assertThat(row.get("dedup_key")).isEqualTo(X + "|2026-09-15|84.96|12|101"));
        assertThat(gapRow(id)).containsEntry("status", "RESOLVED")
                .containsEntry("resolved_by", "BATCH")
                .containsEntry("gap_key", rawKey);
    }

    @Test
    void RESOLVED_IGNORED_결손과_아파트_결손은_건드리지_않는다() {
        rule(X, apartmentA);
        long resolved = gap(trade(X, "12"));
        long ignored = gap(trade(X, "13"));
        jdbcTemplate.update("""
                UPDATE ingest_gap SET status = 'RESOLVED', resolved_at = now(), resolved_by = 'ADMIN:3' WHERE id = ?
                """, resolved);
        jdbcTemplate.update("""
                UPDATE ingest_gap SET status = 'IGNORED', resolved_at = now(), resolved_by = 'ADMIN:3' WHERE id = ?
                """, ignored);
        long apartmentGap = jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES ('APARTMENT', 'APARTMENT_INGEST', 'T161-KAPT', CAST(? AS jsonb), 'GEOCODING_FAILED')
                RETURNING id
                """, Long.class, "{\"kaptCode\":\"T161-KAPT\",\"aptSeq\":\"" + X + "\"}");
        Map<String, Object> resolvedBefore = gapRow(resolved);
        Map<String, Object> ignoredBefore = gapRow(ignored);
        Map<String, Object> apartmentGapBefore = gapRow(apartmentGap);

        ReprocessResult all = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");
        ReprocessResult byIds = reprocessor(500).reprocess(
                ReprocessScope.byGapIds(List.of(resolved, ignored, apartmentGap)), "BATCH"
        );
        ReprocessResult byAptSeq = reprocessor(500).reprocess(ReprocessScope.byAptSeq(X), "BATCH");

        assertThat(all).isEqualTo(ReprocessResult.EMPTY);
        assertThat(byIds).isEqualTo(new ReprocessResult(0, 0, 0, 3, 0));
        assertThat(byAptSeq).isEqualTo(ReprocessResult.EMPTY);
        assertThat(gapRow(resolved)).isEqualTo(resolvedBefore);
        assertThat(gapRow(ignored)).isEqualTo(ignoredBefore);
        assertThat(gapRow(apartmentGap)).isEqualTo(apartmentGapBefore);
        assertThat(transactionCount()).isZero();
    }

    @Test
    void UPSERT가_DB_오류면_그_묶음은_실거래와_결손_모두_원상이고_다음_묶음은_처리하지_않는다() {
        rule(X, apartmentA);
        rule("T161-BAD", apartmentA);
        long first1 = gap(trade(X, "1"));
        long first2 = gap(trade(X, "2"));
        long second1 = gap(trade(X, "3"));
        long second2 = gap(trade("T161-BAD", "4"));
        long third = gap(trade(X, "5"));
        // 테스트용 제약 위반 주입: 두 번째 묶음의 두 번째 UPSERT 행만 실패한다.
        jdbcTemplate.execute("""
                ALTER TABLE apartment_transaction
                    ADD CONSTRAINT ck_test_161_upsert_fail CHECK (apt_seq IS DISTINCT FROM 'T161-BAD') NOT VALID
                """);
        ReprocessResult result;
        try {
            result = reprocessor(2).reprocess(ReprocessScope.all(), "BATCH");
        } finally {
            jdbcTemplate.execute("ALTER TABLE apartment_transaction DROP CONSTRAINT ck_test_161_upsert_fail");
        }

        assertThat(result).isEqualTo(new ReprocessResult(4, 2, 0, 0, 2));
        assertThat(result.hasError()).isTrue();
        assertThat(gapRow(first1)).containsEntry("status", "RESOLVED");
        assertThat(gapRow(first2)).containsEntry("status", "RESOLVED");
        for (long id : List.of(second1, second2, third)) {
            assertThat(gapRow(id)).containsEntry("status", "PENDING")
                    .containsEntry("retry_count", 0)
                    .containsEntry("last_retried_at", null);
        }
        assertThat(transactionCount()).as("첫 묶음 2행만 커밋된다").isEqualTo(2);
    }

    @Test
    void UPSERT_뒤_결손_RESOLVED_갱신이_실패하면_실거래_UPSERT도_롤백된다() {
        rule(X, apartmentA);
        long ok = gap(trade(X, "1"));
        long failing = gap(trade(X, "2"));
        long unmatched = gap(trade(Y, "3"));
        String failingKey = X + "|2026-09-15|84.96|2|101";
        jdbcTemplate.execute("""
                ALTER TABLE ingest_gap
                    ADD CONSTRAINT ck_test_161_resolve_fail
                    CHECK (NOT (status = 'RESOLVED' AND gap_key = '%s')) NOT VALID
                """.formatted(failingKey));
        ReprocessResult result;
        try {
            result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");
        } finally {
            jdbcTemplate.execute("ALTER TABLE ingest_gap DROP CONSTRAINT ck_test_161_resolve_fail");
        }

        assertThat(result).isEqualTo(new ReprocessResult(3, 0, 0, 0, 3));
        assertThat(transactionCount()).isZero();
        for (long id : List.of(ok, failing, unmatched)) {
            assertThat(gapRow(id)).containsEntry("status", "PENDING").containsEntry("retry_count", 0);
        }
    }

    @Test
    void 재시도_기록이_실패하면_같은_묶음의_UPSERT와_RESOLVED도_롤백된다() {
        rule(X, apartmentA);
        long ok = gap(trade(X, "1"));
        long unmatched = gap(trade(Y, "3"));
        jdbcTemplate.execute("""
                ALTER TABLE ingest_gap
                    ADD CONSTRAINT ck_test_161_retry_fail CHECK (retry_count = 0 OR data_type <> 'TRANSACTION') NOT VALID
                """);
        ReprocessResult result;
        try {
            result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");
        } finally {
            jdbcTemplate.execute("ALTER TABLE ingest_gap DROP CONSTRAINT ck_test_161_retry_fail");
        }

        assertThat(result.failedWithError()).isEqualTo(2);
        assertThat(transactionCount()).isZero();
        assertThat(gapRow(ok)).containsEntry("status", "PENDING").containsEntry("resolved_by", null);
        assertThat(gapRow(unmatched)).containsEntry("retry_count", 0);
    }

    @Test
    void 두_실행이_동시에_돌아도_각_결손은_한_번만_해결되고_resolved_합은_100이다() throws Exception {
        rule(X, apartmentA);
        for (int floor = 1; floor <= 100; floor++) {
            gap(trade(X, Integer.toString(floor)));
        }
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<ReprocessResult>> futures = new ArrayList<>();
            for (int thread = 0; thread < 2; thread++) {
                TransactionGapReprocessor reprocessor = reprocessor(10);
                futures.add(executor.submit(() -> {
                    start.await();
                    return reprocessor.reprocess(ReprocessScope.all(), "BATCH");
                }));
            }
            start.countDown();
            ReprocessResult first = futures.get(0).get(60, TimeUnit.SECONDS);
            ReprocessResult second = futures.get(1).get(60, TimeUnit.SECONDS);

            assertThat(first.failedWithError()).isZero();
            assertThat(second.failedWithError()).isZero();
            assertThat(first.resolved() + second.resolved()).isEqualTo(100);
            assertThat(first.targeted() + second.targeted()).isEqualTo(100);
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ingest_gap WHERE status = 'RESOLVED' AND resolved_by = 'BATCH'
                """, Integer.class)).isEqualTo(100);
        assertThat(jdbcTemplate.queryForObject("SELECT MAX(retry_count) FROM ingest_gap", Integer.class)).isZero();
        assertThat(transactionCount()).isEqualTo(100);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT dedup_key) FROM apartment_transaction WHERE apt_seq LIKE 'T161-%'
                """, Integer.class)).isEqualTo(100);
    }

    @Test
    void 다른_실행이_잠근_결손은_기다리지_않고_건너뛴다() throws Exception {
        rule(X, apartmentA);
        long locked = gap(trade(X, "1"));
        long free = gap(trade(X, "2"));

        ReprocessResult result;
        try (Connection other = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        )) {
            other.setAutoCommit(false);
            try (PreparedStatement statement = other.prepareStatement(
                    "SELECT id FROM ingest_gap WHERE id = ? FOR UPDATE"
            )) {
                statement.setLong(1, locked);
                statement.executeQuery().close();
            }
            result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");
            other.rollback();
        }

        assertThat(result).isEqualTo(new ReprocessResult(1, 1, 0, 0, 0));
        assertThat(gapRow(free)).containsEntry("status", "RESOLVED");
        assertThat(gapRow(locked)).containsEntry("status", "PENDING").containsEntry("retry_count", 0);
    }

    @Test
    void 관리자_aptSeq_재처리는_그_단지_결손만_처리하고_resolved_by는_ADMIN이다() {
        rule(X, apartmentA);
        rule(Y, apartmentB);
        long x1 = gap(trade(X, "12"));
        long x2 = gap(trade(X, "13"));
        long y1 = gap(trade(Y, "12"));

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.byAptSeq(" " + X + " "), "ADMIN:7");

        assertThat(result).isEqualTo(new ReprocessResult(2, 2, 0, 0, 0));
        assertThat(gapRow(x1)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:7");
        assertThat(gapRow(x2)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:7");
        assertThat(gapRow(y1)).containsEntry("status", "PENDING").containsEntry("retry_count", 0);
        assertThat(transactions(Y)).isEmpty();
    }

    @Test
    void 관리자_id_재처리는_지정한_PENDING만_처리하고_없는_id는_건너뜀에_센다() {
        rule(X, apartmentA);
        long x1 = gap(trade(X, "12"));
        long x2 = gap(trade(X, "13"));

        ReprocessResult result = reprocessor(500).reprocess(
                ReprocessScope.byGapIds(List.of(x1, 9_999_999L)), "ADMIN:7"
        );

        assertThat(result).isEqualTo(new ReprocessResult(1, 1, 0, 1, 0));
        assertThat(gapRow(x1)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:7");
        assertThat(gapRow(x2)).containsEntry("status", "PENDING").containsEntry("retry_count", 0);
    }

    @Test
    void Job_마지막_Step_범위는_같은_실행의_수집_원장이_기록하거나_재관측한_결손을_건너뛰고_retry_count를_올리지_않는다() {
        rule(X, apartmentA);
        long thisTask = ingestTask("20991231_161", THIS_JOB);
        long otherTask = ingestTask("20991231_162", OTHER_JOB);
        // 빠져야 하는 결손: 이번 실행 원장이 기록(매칭 가능·불가 둘 다), 다른 실행 기록 후 이번 실행이 재관측
        long mineMatchable = gapWithTask(trade(X, "12"), "TRANSACTION_INGEST", thisTask);
        long mineUnmatched = gapWithTask(trade(Y, "12"), "TRANSACTION_INGEST", thisTask);
        long reobserved = gapWithTask(trade(X, "16"), "TRANSACTION_INGEST", otherTask);
        reobserve(trade(X, "16"), thisTask);
        // 처리돼야 하는 결손: 다른 실행, task_id NULL, task_type NULL, 같은 id 값의 다른 원장 유형
        long otherRun = gapWithTask(trade(X, "13"), "TRANSACTION_INGEST", otherTask);
        long nullTaskId = gapWithTask(trade(X, "14"), "TRANSACTION_INGEST", null);
        long nullTaskType = gapWithTask(trade(Y, "13"), null, null);
        long apartmentTaskType = gapWithTask(trade(X, "15"), "APARTMENT_INGEST", thisTask);
        long reprocessTaskType = gapWithTask(trade(Y, "14"), "GAP_REPROCESS", thisTask);
        Map<String, Object> mineMatchableBefore = gapRow(mineMatchable);
        Map<String, Object> mineUnmatchedBefore = gapRow(mineUnmatched);
        Map<String, Object> reobservedBefore = gapRow(reobserved);

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.allExceptJobExecution(THIS_JOB), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(5, 3, 2, 0, 0));
        assertThat(gapRow(mineMatchable)).as("이번 실행 결손은 매칭 가능해도 이번에는 건너뛴다")
                .isEqualTo(mineMatchableBefore);
        assertThat(gapRow(mineUnmatched)).isEqualTo(mineUnmatchedBefore)
                .containsEntry("retry_count", 0)
                .containsEntry("last_retried_at", null);
        assertThat(gapRow(reobserved)).isEqualTo(reobservedBefore).containsEntry("task_id", thisTask);
        assertThat(transactions(X)).extracting(row -> row.get("floor")).containsExactlyInAnyOrder(13, 14, 15);
        for (long id : List.of(otherRun, nullTaskId, apartmentTaskType)) {
            assertThat(gapRow(id)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        }
        for (long id : List.of(nullTaskType, reprocessTaskType)) {
            assertThat(gapRow(id)).containsEntry("status", "PENDING").containsEntry("retry_count", 1);
        }
    }

    @Test
    void 관리자_재처리는_같은_실행의_수집_결손도_빼지_않는다() {
        rule(X, apartmentA);
        long thisTask = ingestTask("20991231_161", THIS_JOB);
        long byId = gapWithTask(trade(X, "12"), "TRANSACTION_INGEST", thisTask);
        long byAptSeq = gapWithTask(trade(X, "13"), "TRANSACTION_INGEST", thisTask);
        long byAll = gapWithTask(trade(Y, "12"), "TRANSACTION_INGEST", thisTask);

        ReprocessResult ids = reprocessor(500).reprocess(ReprocessScope.byGapIds(List.of(byId)), "ADMIN:7");
        ReprocessResult aptSeq = reprocessor(500).reprocess(ReprocessScope.byAptSeq(X), "ADMIN:7");
        ReprocessResult all = reprocessor(500).reprocess(ReprocessScope.all(), "ADMIN:7");

        assertThat(ids).isEqualTo(new ReprocessResult(1, 1, 0, 0, 0));
        assertThat(aptSeq).isEqualTo(new ReprocessResult(1, 1, 0, 0, 0));
        assertThat(all).isEqualTo(new ReprocessResult(1, 0, 1, 0, 0));
        assertThat(gapRow(byId)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:7");
        assertThat(gapRow(byAptSeq)).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:7");
        assertThat(gapRow(byAll)).containsEntry("status", "PENDING").containsEntry("retry_count", 1);
    }

    @Test
    void 잘못된_resolvedBy는_IllegalArgumentException이고_아무것도_바뀌지_않는다() {
        rule(X, apartmentA);
        long id = gap(trade(X, "12"));

        assertThatThrownBy(() -> reprocessor(500).reprocess(ReprocessScope.all(), "admin"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(gapRow(id)).containsEntry("status", "PENDING").containsEntry("retry_count", 0);
        assertThat(transactionCount()).isZero();
    }

    @Test
    void 대상이_없으면_집계_0으로_바로_끝난다() {
        assertThat(reprocessor(500).reprocess(ReprocessScope.all(), "BATCH")).isEqualTo(ReprocessResult.EMPTY);
    }

    @Test
    void payload가_계약과_다르면_건너뛰고_상태를_바꾸지_않으며_다른_결손은_처리한다() {
        rule(X, apartmentA);
        long broken = jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', 'T161-BROKEN', CAST('{"aptSeq": 161}' AS jsonb),
                        'PARSE_ERROR')
                RETURNING id
                """, Long.class);
        long ok = gap(trade(X, "12"));
        Map<String, Object> before = gapRow(broken);

        ReprocessResult result = reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(2, 1, 0, 1, 0));
        assertThat(gapRow(broken)).isEqualTo(before);
        assertThat(gapRow(ok)).containsEntry("status", "RESOLVED");
    }

    @Test
    void 매칭_실패_거래로_apartment_행을_만들지_않는다() {
        gap(trade(Y, "12"));
        int apartmentsBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment", Integer.class);

        reprocessor(500).reprocess(ReprocessScope.all(), "BATCH");

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment", Integer.class))
                .isEqualTo(apartmentsBefore);
    }

    private static TransactionGapReprocessor reprocessor(int batchSize) {
        return new TransactionGapReprocessor(
                new IngestGapRepository(jdbcTemplate),
                new TransactionUpsertRepository(jdbcTemplate),
                new ApartmentMatchSnapshotLoader(jdbcTemplate),
                new DataSourceTransactionManager(dataSource),
                batchSize
        );
    }

    /** 160 결손 payload 계약 필드(값이 있는 것만). 도로명은 어떤 아파트와도 맞지 않는다. */
    private static Map<String, String> trade(String aptSeq, String floor) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("sggCd", "11680");
        payload.put("umdCd", "10100");
        payload.put("umdNm", "역삼동");
        payload.put("aptNm", "백육십일미등록");
        payload.put("aptSeq", aptSeq);
        payload.put("aptDong", "101");
        payload.put("dealYear", "2026");
        payload.put("dealMonth", "9");
        payload.put("dealDay", "15");
        payload.put("dealAmount", "285,000");
        payload.put("excluUseAr", "84.9612");
        payload.put("floor", floor);
        payload.put("roadNm", "백육십일없는길");
        payload.put("roadNmBonbun", "00001");
        payload.put("roadNmBubun", "00000");
        return payload;
    }

    /** 매처 미매칭으로 남은 결손(gap_key = dedup_key). */
    private long gap(Map<String, String> payload) {
        return insertGap(dedupKey(payload), payload, "APARTMENT_NOT_FOUND", "match-v1");
    }

    private static String dedupKey(Map<String, String> payload) {
        return payload.get("aptSeq") + "|2026-09-15|84.96|" + payload.get("floor") + "|101";
    }

    private long insertGap(String gapKey, Map<String, String> payload, String reasonCode, String matcherVersion) {
        try {
            return jdbcTemplate.queryForObject("""
                    INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code, matcher_version)
                    VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, CAST(? AS jsonb), ?, ?)
                    RETURNING id
                    """, Long.class, gapKey, OBJECT_MAPPER.writeValueAsString(new TreeMap<>(payload)),
                    reasonCode, matcherVersion);
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** 수집 Partition 원장 1행({@code job_execution_id} 지정). */
    private long ingestTask(String runKey, long jobExecutionId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, job_execution_id, status)
                VALUES (?, '11680', '202609', ?, 'DONE')
                RETURNING id
                """, Long.class, runKey, jobExecutionId);
    }

    /** 미매칭 결손을 원장 참조({@code task_type}, {@code task_id}, 둘 다 NULL 허용)와 함께 기록한다. */
    private long gapWithTask(Map<String, String> payload, String taskType, Long taskId) {
        long id = gap(payload);
        jdbcTemplate.update(
                "UPDATE ingest_gap SET task_type = ?, task_id = ? WHERE id = ?",
                new Object[]{taskType, taskId, id},
                new int[]{Types.VARCHAR, Types.BIGINT, Types.BIGINT}
        );
        return id;
    }

    /** 160 Writer와 같은 경로로 같은 결손을 다시 관측한다({@code task_id}가 {@code taskId}로 바뀐다). */
    private void reobserve(Map<String, String> payload, long taskId) {
        try {
            new IngestGapRepository(jdbcTemplate).upsertPending(List.of(new IngestGapRepository.PendingGap(
                    IngestGapRepository.IngestDataType.TRANSACTION,
                    IngestGapRepository.IngestTaskType.TRANSACTION_INGEST,
                    taskId,
                    dedupKey(payload),
                    OBJECT_MAPPER.writeValueAsString(new TreeMap<>(payload)),
                    "APARTMENT_NOT_FOUND",
                    null,
                    "match-v1"
            )));
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void rule(String aptSeq, long apartmentId) {
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, '', ?)",
                aptSeq, apartmentId
        );
    }

    private long apartment(String complexCode, String name, String address) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude
                ) VALUES (?, ?, ?, '11680', '역삼동', '1168010100', 127.03, 37.50)
                RETURNING id
                """, Long.class, complexCode, name, address);
    }

    private Map<String, Object> gapRow(long id) {
        return jdbcTemplate.queryForMap("""
                SELECT id, data_type, task_type, task_id, gap_key, payload::text AS payload, reason_code, reason_detail,
                       matcher_version, status, retry_count, created_at, last_seen_at, last_retried_at,
                       resolved_at, resolved_by
                FROM ingest_gap WHERE id = ?
                """, id);
    }

    private List<Map<String, Object>> transactions(String aptSeq) {
        return jdbcTemplate.queryForList(
                "SELECT * FROM apartment_transaction WHERE apt_seq = ? ORDER BY dedup_key", aptSeq
        );
    }

    private int transactionCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq LIKE 'T161-%'", Integer.class
        );
    }
}
