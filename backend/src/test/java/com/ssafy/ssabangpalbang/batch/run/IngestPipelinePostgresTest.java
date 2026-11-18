package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSyncJobConfig;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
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

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.ssafy.ssabangpalbang.batch.run.IngestPipelineTestSupport.awaitPipelineIdle;
import static com.ssafy.ssabangpalbang.batch.run.IngestPipelineTestSupport.executionCount;
import static com.ssafy.ssabangpalbang.batch.run.IngestPipelineTestSupport.executionIds;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.awaitFinished;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * S15P31F104-163 파이프라인(아파트 → 실거래) 순서·runKey 공유·아파트 일부 실패·시작 불가를 실제 PostgreSQL에서 검증한다.
 * 외부 API 클라이언트는 모두 mock이다(실제 공공데이터·카카오 API를 호출하지 않는다). "실행 중"은 mock이 래치에서
 * 기다리게 해서 만든다.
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
class IngestPipelinePostgresTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String GANGNAM = "11680";
    private static final String SEOCHO = "11650";
    private static final long WAIT_SECONDS = 30;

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
    @Qualifier(ApartmentSyncJobConfig.JOB_NAME)
    private Job apartmentSyncJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AptTradeClient tradeClient;

    @MockitoBean
    private AptListClient listClient;

    @MockitoBean
    private AptBasisInfoClient basisInfoClient;

    @MockitoBean
    private KakaoGeocodingClient geocodingClient;

    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch tradeRelease = new CountDownLatch(1);
    private String thisMonth;
    private String todayPrefix;

    @BeforeEach
    void setUp() {
        jobRunner.setPipelinePollInterval(Duration.ofMillis(50));
        thisMonth = YearMonth.now(SEOUL).format(DateTimeFormatter.ofPattern("uuuuMM"));
        todayPrefix = LocalDate.now(SEOUL).format(DateTimeFormatter.BASIC_ISO_DATE) + "_";
        doReturn(List.of()).when(listClient).findBySigunguCode(anyString());
        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
    }

    @AfterEach
    void cleanup() throws Exception {
        release.countDown();
        tradeRelease.countDown();
        awaitPipelineIdle(jobRunner);
        for (String jobName : IngestJobNames.ALL) {
            for (JobExecution running : jobExplorer.findRunningJobExecutions(jobName)) {
                awaitFinished(jobExplorer, running.getId());
            }
        }
        IngestRunTestSupport.cleanup(jdbcTemplate);
        IngestPipelineTestSupport.deleteBatchMetadata(jdbcTemplate, IngestJobNames.ALL);
    }

    @Test
    void 아파트_Job이_성공하면_같은_runKey로_실거래_Job을_실행하고_같은_날_다음_실행은_002다() throws Exception {
        PipelineResult first = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.MANUAL);

        assertThat(first.status()).isEqualTo(RunStatus.STARTED);
        assertThat(first.runKey()).isEqualTo(todayPrefix + "001");
        awaitPipelineIdle(jobRunner);

        JobExecution apartment = jobExplorer.getJobExecution(first.jobExecutionId());
        assertThat(apartment.getJobInstance().getJobName()).isEqualTo(IngestJobNames.APARTMENT_SYNC);
        assertThat(apartment.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartment.getJobParameters().getString("runKey")).isEqualTo(first.runKey());

        List<Long> transactionIds = executionIds(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, first.runKey());
        assertThat(transactionIds).hasSize(1);
        JobExecution transaction = jobExplorer.getJobExecution(transactionIds.get(0));
        assertThat(transaction.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transaction.getJobParameters().getString("runKey")).isEqualTo(first.runKey());
        assertThat(transaction.getJobParameters().getString("fromYm")).isEqualTo(thisMonth);
        assertThat(transaction.getJobParameters().getString("toYm")).isEqualTo(thisMonth);
        assertThat(transaction.getId()).isGreaterThan(apartment.getId());
        assertThat(transaction.getStartTime()).as("실거래 Job은 아파트 Job이 끝난 뒤 시작한다")
                .isAfterOrEqualTo(apartment.getEndTime());
        verify(tradeClient).fetch(GANGNAM, thisMonth);
        verify(tradeClient).fetch(SEOCHO, thisMonth);

        PipelineResult second = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.SCHEDULE);
        assertThat(second.status()).isEqualTo(RunStatus.STARTED);
        assertThat(second.runKey()).isEqualTo(todayPrefix + "002");
        awaitPipelineIdle(jobRunner);
        assertThat(executionIds(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, second.runKey())).hasSize(1);
    }

    @Test
    void 아파트_Job이_한_구만_실패해도_실거래_Job을_같은_runKey로_실행한다() throws Exception {
        doThrow(ExternalApiException.resultCode(ErrorCode.EXTERNAL_API_FAILED, "단지목록 API", "22"))
                .when(listClient).findBySigunguCode(SEOCHO);

        PipelineResult result = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.MANUAL);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        awaitPipelineIdle(jobRunner);
        assertThat(jobExplorer.getJobExecution(result.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(apartmentTaskStatus(result.runKey(), GANGNAM)).isEqualTo("DONE");
        assertThat(apartmentTaskStatus(result.runKey(), SEOCHO)).isEqualTo("FAILED");

        List<Long> transactionIds = executionIds(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, result.runKey());
        assertThat(transactionIds).hasSize(1);
        assertThat(jobExplorer.getJobExecution(transactionIds.get(0)).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }

    @Test
    void 아파트_Job의_모든_구가_실패하면_실거래_Job을_실행하지_않는다() throws Exception {
        // 2026-10-21 사용자 결정 D3: 키 누락·K-apt 전면 장애처럼 모든 Partition이 실패하면 실거래 단계를 건너뛴다.
        doThrow(ExternalApiException.resultCode(ErrorCode.EXTERNAL_API_FAILED, "단지목록 API", "30"))
                .when(listClient).findBySigunguCode(anyString());

        PipelineResult result = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.SCHEDULE);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        awaitPipelineIdle(jobRunner);
        assertThat(jobExplorer.getJobExecution(result.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(apartmentTaskStatus(result.runKey(), GANGNAM)).isEqualTo("FAILED");
        assertThat(apartmentTaskStatus(result.runKey(), SEOCHO)).isEqualTo("FAILED");
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC)).isZero();
    }

    @Test
    void 아파트_Job이_Partition_단계_전에_실패하면_실거래_Job을_실행하지_않는다() throws Exception {
        // 두 번째 구의 원장 행 생성(Partitioner)만 실패시켜 Worker Step이 하나도 없이 Manager Step이 실패하게 한다.
        jdbcTemplate.execute("""
                ALTER TABLE apartment_ingest_task
                    ADD CONSTRAINT ck_test_163_partition_fail CHECK (lawd_code <> '11650') NOT VALID
                """);
        PipelineResult result;
        try {
            result = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.SCHEDULE);
            assertThat(result.status()).isEqualTo(RunStatus.STARTED);
            awaitPipelineIdle(jobRunner);
        } finally {
            jdbcTemplate.execute("ALTER TABLE apartment_ingest_task DROP CONSTRAINT ck_test_163_partition_fail");
        }

        JobExecution apartment = jobExplorer.getJobExecution(result.jobExecutionId());
        assertThat(apartment.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(apartment.getStepExecutions()).extracting(step -> step.getStepName())
                .noneMatch(name -> name.startsWith(ApartmentSyncJobConfig.WORKER_STEP_NAME + ":"));
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC)).isZero();
    }

    @Test
    void 아파트_Job이_이미_실행_중이면_ALREADY_RUNNING이고_실거래_Job을_실행하지_않는다() throws Exception {
        String failedRunKey = failedApartmentRun();
        CountDownLatch entered = blockApartmentList();
        RunResult running = jobRunner.restart(IngestJobNames.APARTMENT_SYNC, failedRunKey);
        assertThat(running.status()).isEqualTo(RunStatus.STARTED);
        assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        PipelineResult result = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.SCHEDULE);

        assertThat(result.status()).isEqualTo(RunStatus.ALREADY_RUNNING);
        assertThat(result.runKey()).isNull();
        assertThat(result.jobExecutionId()).isEqualTo(running.jobExecutionId());
        assertThat(jobRunner.isPipelineActive()).isFalse();

        release.countDown();
        assertThat(awaitFinished(jobExplorer, running.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC)).isZero();
        assertThat(executionCount(jdbcTemplate, IngestJobNames.APARTMENT_SYNC)).as("실패 실행 + 재시작 실행만 있다")
                .isEqualTo(2);
    }

    @Test
    void 파이프라인_진행_중에는_새_파이프라인과_재시작이_ALREADY_RUNNING이다() throws Exception {
        CountDownLatch apartmentEntered = blockApartmentList();
        PipelineResult first = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.MANUAL);
        assertThat(first.status()).isEqualTo(RunStatus.STARTED);
        assertThat(apartmentEntered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        PipelineResult duringApartment = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.SCHEDULE);
        RunResult restartDuringApartment = jobRunner.restart(IngestJobNames.APARTMENT_SYNC, first.runKey());
        assertThat(duringApartment.status()).isEqualTo(RunStatus.ALREADY_RUNNING);
        assertThat(restartDuringApartment.status()).isEqualTo(RunStatus.ALREADY_RUNNING);

        CountDownLatch tradeEntered = blockTradeFetch();
        release.countDown();
        assertThat(tradeEntered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        PipelineResult duringTransaction = jobRunner.startPipeline(thisMonth, thisMonth, PipelineTrigger.MANUAL);
        assertThat(duringTransaction.status()).isEqualTo(RunStatus.ALREADY_RUNNING);
        assertThat(jobRunner.isPipelineActive()).isTrue();

        tradeRelease.countDown();
        awaitPipelineIdle(jobRunner);
        assertThat(executionCount(jdbcTemplate, IngestJobNames.APARTMENT_SYNC)).isEqualTo(1);
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC)).isEqualTo(1);
        assertThat(executionIds(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, first.runKey())).hasSize(1);
    }

    @Test
    void 기간이_올바르지_않으면_INVALID이고_아무것도_실행하지_않는다() {
        String nextMonth = YearMonth.now(SEOUL).plusMonths(1).format(DateTimeFormatter.ofPattern("uuuuMM"));
        String lastMonth = YearMonth.now(SEOUL).minusMonths(1).format(DateTimeFormatter.ofPattern("uuuuMM"));

        PipelineResult future = jobRunner.startPipeline(thisMonth, nextMonth, PipelineTrigger.MANUAL);
        PipelineResult reversed = jobRunner.startPipeline(thisMonth, lastMonth, PipelineTrigger.MANUAL);
        PipelineResult malformed = jobRunner.startPipeline("202613", thisMonth, PipelineTrigger.MANUAL);

        assertThat(List.of(future, reversed, malformed)).extracting(PipelineResult::status)
                .containsOnly(RunStatus.INVALID);
        assertThat(List.of(future, reversed, malformed)).extracting(PipelineResult::runKey).containsOnlyNulls();
        assertThat(jobRunner.isPipelineActive()).isFalse();
        assertThat(executionCount(jdbcTemplate, IngestJobNames.APARTMENT_SYNC)).isZero();
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC)).isZero();
    }

    /** 단지목록 조회가 {@link #release}까지 기다린다. 돌려준 래치는 첫 조회가 들어오면 열린다. */
    private CountDownLatch blockApartmentList() {
        CountDownLatch entered = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            awaitRelease();
            return List.of();
        }).when(listClient).findBySigunguCode(anyString());
        return entered;
    }

    /** 실거래 조회가 {@link #tradeRelease}까지 기다린다. 돌려준 래치는 첫 조회가 들어오면 열린다. */
    private CountDownLatch blockTradeFetch() {
        CountDownLatch entered = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            if (!tradeRelease.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("테스트 지연 mock이 풀리지 않았습니다.");
            }
            return new TradeFetchResult(List.of(), 0, 1);
        }).when(tradeClient).fetch(anyString(), anyString());
        return entered;
    }

    private void awaitRelease() throws InterruptedException {
        if (!release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("테스트 지연 mock이 풀리지 않았습니다.");
        }
    }

    /** 오늘 runKey와 겹치지 않는 날짜로 실패한 아파트 실행을 만든다(재시작 대상). */
    private String failedApartmentRun() throws Exception {
        String runKey = "20200101_001";
        doThrow(ExternalApiException.resultCode(ErrorCode.EXTERNAL_API_FAILED, "단지목록 API", "22"))
                .when(listClient).findBySigunguCode(anyString());
        JobExecution execution = jobLauncher.run(apartmentSyncJob, new JobParametersBuilder()
                .addString("runKey", runKey)
                .toJobParameters());
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        doReturn(List.of()).when(listClient).findBySigunguCode(anyString());
        return runKey;
    }

    private String apartmentTaskStatus(String runKey, String lawdCode) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM apartment_ingest_task WHERE run_key = ? AND lawd_code = ?",
                String.class, runKey, lawdCode);
    }
}
