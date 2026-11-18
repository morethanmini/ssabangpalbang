package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSyncJobConfig;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncJobConfig;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.GANGNAM;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.SEOCHO;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.awaitFinished;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.matchedTrades;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * S15P31F104-162 기동 시 중단 실행 정리를 실제 PostgreSQL(Flyway V39까지)에서 검증한다.
 * "서버 강제 종료"는 실패한 실행의 메타·원장을 SQL로 실행 중 상태(STARTED·RUNNING)로 되돌려 재현한다.
 * 외부 API 클라이언트는 mock이다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never",
        "batch.ingest.lawd-codes=11680,11650",
        "dataload.request-delay-ms=0",
        "batch.ingest.transaction.retry-backoff-ms=0",
        "batch.ingest.apartment.retry-backoff-ms=0"
})
@ActiveProfiles("test")
@Testcontainers
class InterruptedExecutionRecoveryPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String SEP = "202609";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        IngestRunTestSupport.registerPostgres(registry, POSTGRES);
    }

    @Autowired
    private ConfigurableApplicationContext applicationContext;

    @Autowired
    private IngestJobRunner jobRunner;

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    private JobExplorer jobExplorer;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    @Qualifier(TransactionSyncJobConfig.JOB_NAME)
    private Job transactionSyncJob;

    @Autowired
    @Qualifier(ApartmentSyncJobConfig.JOB_NAME)
    private Job apartmentSyncJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AptTradeClient tradeClient;

    @MockitoBean
    private AptListClient listClient;

    @BeforeEach
    void setUp() {
        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
        doReturn(List.of()).when(listClient).findBySigunguCode(anyString());
        IngestRunTestSupport.seedApartments(jdbcTemplate, 231);
    }

    @AfterEach
    void cleanup() {
        IngestRunTestSupport.cleanup(jdbcTemplate);
    }

    @Test
    void 강제_종료로_남은_STARTED_실행과_RUNNING_원장을_기동_시_FAILED로_정리하고_이어서_재시작할_수_있다() throws Exception {
        String runKey = nextRunKey();
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        )).when(tradeClient).fetch(anyString(), anyString());
        JobExecution failed = runTransaction(runKey);
        simulateKilledDuringExecution(failed.getId(), runKey);
        assertThat(jobRunner.restart(TransactionSyncJobConfig.JOB_NAME, runKey).status())
                .as("정리 전에는 실행 중으로 보여 재시작할 수 없다").isEqualTo(RunStatus.ALREADY_RUNNING);
        assertThat(runningLedgerCount(runKey)).isEqualTo(2);

        publishApplicationReady();

        Map<String, Object> job = jdbcTemplate.queryForMap(
                "SELECT status, exit_code, exit_message, end_time FROM batch_job_execution WHERE job_execution_id = ?",
                failed.getId()
        );
        assertThat(job).containsEntry("status", "FAILED").containsEntry("exit_code", "FAILED");
        assertThat((String) job.get("exit_message")).contains(InterruptedExecutionRecovery.EXIT_DESCRIPTION);
        assertThat(job.get("end_time")).isNotNull();
        List<Map<String, Object>> steps = jdbcTemplate.queryForList(
                "SELECT status, exit_code, exit_message, end_time FROM batch_step_execution WHERE job_execution_id = ?",
                failed.getId()
        );
        assertThat(steps).hasSize(3).allSatisfy(step -> {
            assertThat(step).containsEntry("status", "FAILED").containsEntry("exit_code", "FAILED");
            assertThat((String) step.get("exit_message")).contains(InterruptedExecutionRecovery.EXIT_DESCRIPTION);
            assertThat(step.get("end_time")).isNotNull();
        });
        assertThat(jdbcTemplate.queryForList("""
                SELECT status, last_error_code FROM transaction_ingest_task WHERE run_key = ?
                """, runKey)).hasSize(2).allSatisfy(task -> assertThat(task)
                .containsEntry("status", "FAILED")
                .containsEntry("last_error_code", InterruptedExecutionRecovery.INTERRUPTED_ERROR_CODE));

        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
        doReturn(new TradeFetchResult(matchedTrades(5, "9"), 5, 1)).when(tradeClient).fetch(GANGNAM, SEP);
        RunResult result = jobRunner.restart(TransactionSyncJobConfig.JOB_NAME, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        assertThat(awaitFinished(jobExplorer, result.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForList("""
                SELECT status, retry_count, last_error_code FROM transaction_ingest_task WHERE run_key = ?
                """, runKey)).hasSize(2).allSatisfy(task -> assertThat(task)
                .containsEntry("status", "DONE")
                .containsEntry("retry_count", 1)
                .containsEntry("last_error_code", null));
        assertThat(jdbcTemplate.queryForObject("""
                SELECT fetched_count FROM transaction_ingest_task WHERE run_key = ? AND lawd_code = ?
                """, Integer.class, runKey, GANGNAM)).isEqualTo(5);
    }

    @Test
    void STARTING_실행과_STOPPING_실행도_FAILED로_정리한다() throws Exception {
        String transactionRunKey = nextRunKey();
        JobExecution starting = jobRepository.createJobExecution(
                TransactionSyncJobConfig.JOB_NAME, transactionParameters(transactionRunKey)
        );
        String apartmentRunKey = nextRunKey();
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "단지목록 API", "22"
        )).when(listClient).findBySigunguCode(anyString());
        JobExecution stopping = jobLauncher.run(apartmentSyncJob, new JobParametersBuilder()
                .addString("runKey", apartmentRunKey)
                .toJobParameters());
        jdbcTemplate.update("""
                UPDATE batch_job_execution SET status = 'STOPPING', exit_code = 'UNKNOWN', end_time = NULL
                WHERE job_execution_id = ?
                """, stopping.getId());
        jdbcTemplate.update("""
                UPDATE batch_step_execution SET status = 'STARTED', exit_code = 'EXECUTING', end_time = NULL
                WHERE job_execution_id = ? AND step_name LIKE 'apartmentSyncWorkerStep:%'
                """, stopping.getId());
        jdbcTemplate.update("""
                UPDATE apartment_ingest_task SET status = 'RUNNING', finished_at = NULL, last_error_code = NULL
                WHERE run_key = ?
                """, apartmentRunKey);

        publishApplicationReady();

        assertThat(jdbcTemplate.queryForList(
                "SELECT status FROM batch_job_execution WHERE job_execution_id IN (?, ?)", String.class,
                starting.getId(), stopping.getId()
        )).containsOnly("FAILED").hasSize(2);
        assertThat(jdbcTemplate.queryForList(
                "SELECT status FROM batch_step_execution WHERE job_execution_id = ?", String.class, stopping.getId()
        )).containsOnly("FAILED");
        assertThat(jdbcTemplate.queryForList(
                "SELECT status, last_error_code FROM apartment_ingest_task WHERE run_key = ?", apartmentRunKey
        )).hasSize(2).allSatisfy(task -> assertThat(task)
                .containsEntry("status", "FAILED")
                .containsEntry("last_error_code", InterruptedExecutionRecovery.INTERRUPTED_ERROR_CODE));
    }

    @Test
    void 정상_데이터와_다른_Job_이름의_실행은_바꾸지_않는다() throws Exception {
        doReturn(new TradeFetchResult(matchedTrades(3, "9"), 3, 1)).when(tradeClient).fetch(GANGNAM, SEP);
        JobExecution completed = runTransaction(nextRunKey());
        assertThat(completed.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        )).when(tradeClient).fetch(SEOCHO, SEP);
        assertThat(runTransaction(nextRunKey()).getStatus()).isEqualTo(BatchStatus.FAILED);
        JobExecution otherJob = jobRepository.createJobExecution(
                "otherTestJob", new JobParametersBuilder().addString("runKey", nextRunKey()).toJobParameters()
        );
        List<Map<String, Object>> jobsBefore = jobExecutionRows();
        List<Map<String, Object>> stepsBefore = stepExecutionRows();
        List<Map<String, Object>> tasksBefore = taskRows();

        publishApplicationReady();

        assertThat(jobExecutionRows()).isEqualTo(jobsBefore);
        assertThat(stepExecutionRows()).isEqualTo(stepsBefore);
        assertThat(taskRows()).isEqualTo(tasksBefore);
        assertThat(jobExplorer.getJobExecution(otherJob.getId()).getStatus()).isEqualTo(BatchStatus.STARTING);
    }

    /** 강제 종료 재현: 실행·Step 실행을 STARTED, 원장을 RUNNING으로 되돌린다(종료 시각 없음). */
    private void simulateKilledDuringExecution(long jobExecutionId, String runKey) {
        jdbcTemplate.update("""
                UPDATE batch_job_execution SET status = 'STARTED', exit_code = 'UNKNOWN', exit_message = '', end_time = NULL
                WHERE job_execution_id = ?
                """, jobExecutionId);
        jdbcTemplate.update("""
                UPDATE batch_step_execution SET status = 'STARTED', exit_code = 'EXECUTING', exit_message = '', end_time = NULL
                WHERE job_execution_id = ?
                """, jobExecutionId);
        jdbcTemplate.update("""
                UPDATE transaction_ingest_task
                SET status = 'RUNNING', finished_at = NULL, last_error_code = NULL, last_error_message = NULL
                WHERE run_key = ?
                """, runKey);
    }

    private void publishApplicationReady() {
        applicationContext.publishEvent(new ApplicationReadyEvent(
                new SpringApplication(), new String[0], applicationContext, Duration.ZERO
        ));
    }

    private JobExecution runTransaction(String runKey) throws Exception {
        return jobLauncher.run(transactionSyncJob, transactionParameters(runKey));
    }

    private static JobParameters transactionParameters(String runKey) {
        return new JobParametersBuilder()
                .addString("runKey", runKey)
                .addString("fromYm", SEP)
                .addString("toYm", SEP)
                .toJobParameters();
    }

    private static String nextRunKey() {
        return "20261021_%03d".formatted(200 + RUN_SEQUENCE.incrementAndGet());
    }

    private int runningLedgerCount(String runKey) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transaction_ingest_task WHERE run_key = ? AND status = 'RUNNING'",
                Integer.class, runKey
        );
    }

    private List<Map<String, Object>> jobExecutionRows() {
        return jdbcTemplate.queryForList("SELECT * FROM batch_job_execution ORDER BY job_execution_id");
    }

    private List<Map<String, Object>> stepExecutionRows() {
        return jdbcTemplate.queryForList("SELECT * FROM batch_step_execution ORDER BY step_execution_id");
    }

    private List<Map<String, Object>> taskRows() {
        return jdbcTemplate.queryForList("""
                SELECT 'T' AS kind, id, run_key, status, retry_count, last_error_code, updated_at
                FROM transaction_ingest_task
                UNION ALL
                SELECT 'A' AS kind, id, run_key, status, retry_count, last_error_code, updated_at
                FROM apartment_ingest_task
                ORDER BY kind, id
                """);
    }
}
