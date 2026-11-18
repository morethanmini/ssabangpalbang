package com.ssafy.ssabangpalbang.batch.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncJobConfig;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.GANGNAM;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.SEOCHO;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.awaitFinished;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.executionCount;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.matchedTrades;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.unmatchedTrade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * S15P31F104-162 재시작 인수 조건을 실제 PostgreSQL(Flyway V39까지)에서 검증한다. 실거래 API 클라이언트는 mock이다.
 * 완료 Partition 건너뛰기는 Spring Batch 재시작(결정적 Partition 이름)에 맡긴 결과를 확인한다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never",
        "batch.ingest.lawd-codes=11680,11650",
        "dataload.request-delay-ms=0",
        "batch.ingest.transaction.retry-backoff-ms=0"
})
@ActiveProfiles("test")
@Testcontainers
class IngestJobRestartPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String JOB = TransactionSyncJobConfig.JOB_NAME;
    private static final String AUG = "202608";
    private static final String SEP = "202609";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        IngestRunTestSupport.registerPostgres(registry, POSTGRES);
    }

    @Autowired
    private IngestJobRunner jobRunner;

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    private JobExplorer jobExplorer;

    @Autowired
    @Qualifier(TransactionSyncJobConfig.JOB_NAME)
    private Job transactionSyncJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AptTradeClient tradeClient;

    private List<Long> apartmentIds;

    @BeforeEach
    void setUp() {
        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
        apartmentIds = IngestRunTestSupport.seedApartments(jdbcTemplate, 231);
    }

    @AfterEach
    void cleanup() {
        IngestRunTestSupport.cleanup(jdbcTemplate);
    }

    @Test
    void 네_Partition_중_하나가_실패한_runKey를_재시작하면_그_Partition만_다시_실행하고_완료_원장은_그대로다() throws Exception {
        String runKey = "20261021_001";
        givenTrades(GANGNAM, AUG, matchedTrades(10, "8"));
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        )).when(tradeClient).fetch(GANGNAM, SEP);
        JobExecution first = run(runKey, AUG, SEP);
        assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "FAILED").containsEntry("retry_count", 0);
        Map<String, Map<String, Object>> doneBefore = Map.of(
                "gangnam-aug", task(runKey, GANGNAM, AUG),
                "seocho-aug", task(runKey, SEOCHO, AUG),
                "seocho-sep", task(runKey, SEOCHO, SEP)
        );
        assertThat(doneBefore.values()).allSatisfy(task -> assertThat(task).containsEntry("status", "DONE"));

        givenTrades(GANGNAM, SEP, matchedTrades(20, "9"));
        clearInvocations(tradeClient);
        RunResult result = jobRunner.restart(JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        assertThat(result.jobExecutionId()).isNotNull().isNotEqualTo(first.getId());
        JobExecution restarted = awaitFinished(jobExplorer, result.jobExecutionId());
        assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(restarted.getJobParameters()).isEqualTo(first.getJobParameters());
        assertThat(restarted.getJobInstance().getInstanceId()).isEqualTo(first.getJobInstance().getInstanceId());
        verify(tradeClient, times(1)).fetch(GANGNAM, SEP);
        verify(tradeClient, never()).fetch(GANGNAM, AUG);
        verify(tradeClient, never()).fetch(eq(SEOCHO), anyString());
        assertThat(workerStepNames(restarted))
                .containsExactly(TransactionSyncJobConfig.WORKER_STEP_NAME + ":" + GANGNAM + "_" + SEP);

        assertThat(task(runKey, GANGNAM, AUG)).isEqualTo(doneBefore.get("gangnam-aug"));
        assertThat(task(runKey, SEOCHO, AUG)).isEqualTo(doneBefore.get("seocho-aug"));
        assertThat(task(runKey, SEOCHO, SEP)).isEqualTo(doneBefore.get("seocho-sep"));
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "DONE")
                .containsEntry("retry_count", 1)
                .containsEntry("fetched_count", 20)
                .containsEntry("inserted_count", 20)
                .containsEntry("last_error_code", null)
                .containsEntry("job_execution_id", restarted.getId());
        assertThat(transactionCount()).isEqualTo(30);
        assertThat(executionCount(jdbcTemplate, JOB, runKey)).isEqualTo(2);
    }

    @Test
    void 두번째_Chunk_쓰기에서_실패한_1350건_Partition을_재시작하면_중복_없이_1350행이고_원장은_마지막_실행_기준이다() throws Exception {
        String runKey = nextRunKey();
        givenTrades(GANGNAM, SEP, matchedTrades(1350, "9"));
        // 1,350번째 거래(아파트 195, 15층 중 6층)만 막는다: 기본 chunk-size 1000이라 두 번째 Chunk 쓰기가 실패한다.
        JobExecution first = runWithBlockedRow(runKey, "T162-195", 6);

        assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(transactionCount()).as("첫 Chunk는 커밋됐다").isEqualTo(1000);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "DB_ERROR")
                .containsEntry("fetched_count", 1000)
                .containsEntry("inserted_count", 1000);

        RunResult result = jobRunner.restart(JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        assertThat(awaitFinished(jobExplorer, result.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactionCount()).isEqualTo(1350);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT dedup_key) FROM apartment_transaction WHERE apt_seq LIKE 'T162-%'", Integer.class
        )).isEqualTo(1350);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 1350)
                .containsEntry("matched_count", 1350)
                .containsEntry("inserted_count", 350)
                .containsEntry("updated_count", 0)
                .containsEntry("retry_count", 1);
    }

    @Test
    void 미매칭_6건이_있는_Partition을_재시작해도_PENDING_결손은_6행이고_원장_gap은_6이다() throws Exception {
        String runKey = nextRunKey();
        List<AptTradeItem> trades = new ArrayList<>();
        for (int number = 1; number <= 6; number++) {
            trades.add(unmatchedTrade(number, "9"));
        }
        trades.addAll(matchedTrades(1344, "9"));
        givenTrades(GANGNAM, SEP, trades);
        // 마지막 거래(아파트 189, 6층)만 막는다. 결손 6건은 첫 Chunk에서 이미 커밋된다.
        JobExecution first = runWithBlockedRow(runKey, "T162-189", 6);

        assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(pendingGapCount()).isEqualTo(6);

        RunResult result = jobRunner.restart(JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        assertThat(awaitFinished(jobExplorer, result.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(pendingGapCount()).isEqualTo(6);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class)).isEqualTo(6);
        Map<String, Object> task = task(runKey, GANGNAM, SEP);
        assertThat(task).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 1350)
                .containsEntry("matched_count", 1344)
                .containsEntry("gap_count", 6)
                .containsEntry("inserted_count", 350)
                .containsEntry("retry_count", 1);
        assertThat(jdbcTemplate.queryForList(
                "SELECT DISTINCT task_id FROM ingest_gap WHERE status = 'PENDING'", Long.class
        )).containsExactly((Long) task.get("id"));
        assertThat(transactionCount()).isEqualTo(1344);
    }

    @Test
    void 마지막_실행이_COMPLETED면_ALREADY_COMPLETED이고_새_실행을_만들지_않는다() throws Exception {
        String runKey = nextRunKey();
        givenTrades(GANGNAM, SEP, matchedTrades(3, "9"));
        JobExecution completed = run(runKey, SEP, SEP);
        assertThat(completed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        int executionsBefore = totalExecutionCount();

        RunResult result = jobRunner.restart(JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.ALREADY_COMPLETED);
        assertThat(result.jobExecutionId()).isEqualTo(completed.getId());
        assertThat(totalExecutionCount()).isEqualTo(executionsBefore);
    }

    @Test
    void 기록이_없는_runKey는_NOT_FOUND이고_잘못된_Job_이름이나_빈_runKey는_INVALID다() throws Exception {
        String runKey = nextRunKey();
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        )).when(tradeClient).fetch(GANGNAM, SEP);
        assertThat(run(runKey, SEP, SEP).getStatus()).isEqualTo(BatchStatus.FAILED);
        int executionsBefore = totalExecutionCount();

        assertThat(jobRunner.restart(JOB, "29991231_999").status()).isEqualTo(RunStatus.NOT_FOUND);
        assertThat(jobRunner.restart(IngestJobNames.APARTMENT_SYNC, runKey).status())
                .as("runKey는 Job 이름별로 찾는다").isEqualTo(RunStatus.NOT_FOUND);
        RunResult invalidName = jobRunner.restart("foo", runKey);
        assertThat(invalidName.status()).isEqualTo(RunStatus.INVALID);
        assertThat(invalidName.jobExecutionId()).isNull();
        assertThat(jobRunner.restart(null, runKey).status()).isEqualTo(RunStatus.INVALID);
        assertThat(jobRunner.restart(JOB, " ").status()).isEqualTo(RunStatus.INVALID);
        assertThat(jobRunner.restart(JOB, null).status()).isEqualTo(RunStatus.INVALID);
        assertThat(totalExecutionCount()).isEqualTo(executionsBefore);
    }

    @Test
    void 같은_runKey로_기간이_다른_실행이_둘이면_INVALID다() throws Exception {
        String runKey = nextRunKey();
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        )).when(tradeClient).fetch(anyString(), anyString());
        run(runKey, SEP, SEP);
        run(runKey, AUG, SEP);

        RunResult result = jobRunner.restart(JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.INVALID);
        assertThat(executionCount(jdbcTemplate, JOB, runKey)).isEqualTo(2);
    }

    @Test
    void 결손_재처리_Step만_실패한_뒤_재시작하면_Partition은_건너뛰고_재처리_Step만_다시_실행한다() throws Exception {
        String runKey = nextRunKey();
        givenTrades(GANGNAM, SEP, matchedTrades(5, "9"));
        long oldGap = oldMonthGap("T162-OLD");
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('T162-OLD', '', ?)",
                apartmentIds.get(0)
        );
        // 테스트용 제약 위반 주입: 재처리의 결손 RESOLVED 갱신만 실패한다.
        jdbcTemplate.execute("""
                ALTER TABLE ingest_gap
                    ADD CONSTRAINT ck_test_162_reprocess_fail CHECK (NOT (status = 'RESOLVED' AND gap_key LIKE 'T162-OLD|%'))
                    NOT VALID
                """);
        JobExecution first;
        try {
            first = run(runKey, SEP, SEP);
        } finally {
            jdbcTemplate.execute("ALTER TABLE ingest_gap DROP CONSTRAINT ck_test_162_reprocess_fail");
        }
        assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(stepStatus(first, TransactionSyncJobConfig.MANAGER_STEP_NAME)).isEqualTo(BatchStatus.COMPLETED);
        assertThat(stepStatus(first, TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME)).isEqualTo(BatchStatus.FAILED);
        Map<String, Object> taskBefore = task(runKey, GANGNAM, SEP);
        clearInvocations(tradeClient);

        RunResult result = jobRunner.restart(JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        JobExecution restarted = awaitFinished(jobExplorer, result.jobExecutionId());
        assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(restarted.getStepExecutions()).extracting(StepExecution::getStepName)
                .containsExactly(TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        verify(tradeClient, never()).fetch(anyString(), anyString());
        assertThat(jdbcTemplate.queryForMap("SELECT status, resolved_by FROM ingest_gap WHERE id = ?", oldGap))
                .containsEntry("status", "RESOLVED")
                .containsEntry("resolved_by", "BATCH");
        assertThat(task(runKey, GANGNAM, SEP)).isEqualTo(taskBefore);
    }

    /** {@code aptSeq}·{@code floor}가 같은 행의 INSERT만 실패시키는 임시 제약을 건 채 실행한다. */
    private JobExecution runWithBlockedRow(String runKey, String aptSeq, int floor) throws Exception {
        jdbcTemplate.execute("ALTER TABLE apartment_transaction ADD CONSTRAINT ck_test_162_chunk_fail CHECK (NOT (apt_seq = '"
                + aptSeq + "' AND floor = " + floor + ")) NOT VALID");
        try {
            return run(runKey, SEP, SEP);
        } finally {
            jdbcTemplate.execute("ALTER TABLE apartment_transaction DROP CONSTRAINT ck_test_162_chunk_fail");
        }
    }

    /** 수집 범위(202609) 밖인 2019-01 계약 거래의 미매칭 결손. payload는 160 Writer와 같은 형식이다. */
    private long oldMonthGap(String aptSeq) throws Exception {
        AptTradeItem item = new AptTradeItem(
                "옛미등록", aptSeq, "2019", "1", "15", "285,000", "84.9612", "12", null, "없는길", "00099", "00000",
                GANGNAM, "10100", "101", null, "역삼동"
        );
        Map<String, String> payload = new TreeMap<>(TradeNormalizer.payload(item));
        return jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code, matcher_version)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, CAST(? AS jsonb), 'APARTMENT_NOT_FOUND', 'match-v1')
                RETURNING id
                """, Long.class, aptSeq + "|2019-01-15|84.96|12|101", new ObjectMapper().writeValueAsString(payload));
    }

    private JobExecution run(String runKey, String fromYm, String toYm) throws Exception {
        return jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", runKey)
                .addString("fromYm", fromYm)
                .addString("toYm", toYm)
                .toJobParameters());
    }

    private static String nextRunKey() {
        return "20261021_%03d".formatted(100 + RUN_SEQUENCE.incrementAndGet());
    }

    private void givenTrades(String lawdCode, String dealYm, List<AptTradeItem> trades) {
        doReturn(new TradeFetchResult(trades, trades.size(), 1)).when(tradeClient).fetch(lawdCode, dealYm);
    }

    private static List<String> workerStepNames(JobExecution execution) {
        return execution.getStepExecutions().stream()
                .map(StepExecution::getStepName)
                .filter(name -> name.startsWith(TransactionSyncJobConfig.WORKER_STEP_NAME + ":"))
                .toList();
    }

    private static BatchStatus stepStatus(JobExecution execution, String stepName) {
        return execution.getStepExecutions().stream()
                .filter(step -> step.getStepName().equals(stepName))
                .findFirst()
                .map(StepExecution::getStatus)
                .orElseThrow(() -> new AssertionError("Step이 실행되지 않았습니다: " + stepName));
    }

    private Map<String, Object> task(String runKey, String lawdCode, String dealYm) {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM transaction_ingest_task WHERE run_key = ? AND lawd_code = ? AND deal_ym = ?",
                runKey, lawdCode, dealYm
        );
    }

    private int transactionCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq LIKE 'T162-%'", Integer.class
        );
    }

    private int pendingGapCount() {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                """, Integer.class);
    }

    private int totalExecutionCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM batch_job_execution", Integer.class);
    }
}
