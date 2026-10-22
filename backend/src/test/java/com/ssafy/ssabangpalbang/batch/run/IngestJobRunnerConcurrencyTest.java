package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.awaitFinished;
import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.executionCount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * S15P31F104-162 동시 실행 차단을 실제 PostgreSQL(Flyway V39까지)에서 검증한다. 외부 API 클라이언트는 mock이며,
 * "실행 중"은 mock이 래치에서 기다리게 해서 만든다(테스트용 지연 mock).
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never",
        "batch.ingest.lawd-codes=11680",
        "dataload.request-delay-ms=0",
        "batch.ingest.transaction.retry-backoff-ms=0",
        "batch.ingest.apartment.retry-backoff-ms=0"
})
@ActiveProfiles("test")
@Testcontainers
class IngestJobRunnerConcurrencyTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String SEP = "202609";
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

    @MockitoBean
    private AptBasisInfoClient basisInfoClient;

    @MockitoBean
    private KakaoGeocodingClient geocodingClient;

    private final CountDownLatch release = new CountDownLatch(1);
    private final List<Long> startedExecutionIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
        doReturn(List.of()).when(listClient).findBySigunguCode(anyString());
    }

    @AfterEach
    void cleanup() throws Exception {
        release.countDown();
        for (Long id : startedExecutionIds) {
            awaitFinished(jobExplorer, id);
        }
        IngestRunTestSupport.cleanup(jdbcTemplate);
    }

    @Test
    void 아파트_Job_실행_중이면_실거래_재시작도_같은_아파트_runKey_재시작도_ALREADY_RUNNING이다() throws Exception {
        String transactionRunKey = failedTransactionRun();
        String apartmentRunKey = failedApartmentRun();
        CountDownLatch entered = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            awaitRelease();
            return List.of();
        }).when(listClient).findBySigunguCode(anyString());

        RunResult apartment = jobRunner.restart(IngestJobNames.APARTMENT_SYNC, apartmentRunKey);
        assertThat(apartment.status()).isEqualTo(RunStatus.STARTED);
        startedExecutionIds.add(apartment.jobExecutionId());
        assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        RunResult transaction = jobRunner.restart(IngestJobNames.TRANSACTION_SYNC, transactionRunKey);
        RunResult sameApartment = jobRunner.restart(IngestJobNames.APARTMENT_SYNC, apartmentRunKey);

        assertThat(transaction.status()).isEqualTo(RunStatus.ALREADY_RUNNING);
        assertThat(transaction.jobExecutionId()).isEqualTo(apartment.jobExecutionId());
        assertThat(sameApartment.status()).isEqualTo(RunStatus.ALREADY_RUNNING);
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, transactionRunKey)).isEqualTo(1);
        assertThat(executionCount(jdbcTemplate, IngestJobNames.APARTMENT_SYNC, apartmentRunKey)).isEqualTo(2);

        release.countDown();
        assertThat(awaitFinished(jobExplorer, apartment.jobExecutionId()).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        RunResult afterFinished = jobRunner.restart(IngestJobNames.TRANSACTION_SYNC, transactionRunKey);
        assertThat(afterFinished.status()).as("아파트 Job이 끝나면 실거래 재시작이 가능하다").isEqualTo(RunStatus.STARTED);
        startedExecutionIds.add(afterFinished.jobExecutionId());
    }

    @Test
    void 실거래_Job_실행_중이면_다른_runKey_재시작도_ALREADY_RUNNING이다() throws Exception {
        String runningKey = failedTransactionRun();
        String otherKey = failedTransactionRun();
        CountDownLatch entered = blockTradeFetch();

        RunResult running = jobRunner.restart(IngestJobNames.TRANSACTION_SYNC, runningKey);
        assertThat(running.status()).isEqualTo(RunStatus.STARTED);
        startedExecutionIds.add(running.jobExecutionId());
        assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

        RunResult other = jobRunner.restart(IngestJobNames.TRANSACTION_SYNC, otherKey);

        assertThat(other.status()).isEqualTo(RunStatus.ALREADY_RUNNING);
        assertThat(other.jobExecutionId()).isEqualTo(running.jobExecutionId());
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, otherKey)).isEqualTo(1);
    }

    @Test
    void 두_스레드가_같은_FAILED_runKey로_동시에_재시작하면_하나만_STARTED이고_실행은_1개만_늘어난다() throws Exception {
        String runKey = failedTransactionRun();
        int executionsBefore = executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, runKey);
        blockTradeFetch();
        CyclicBarrier barrier = new CyclicBarrier(2);
        Callable<RunResult> restart = () -> {
            barrier.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return jobRunner.restart(IngestJobNames.TRANSACTION_SYNC, runKey);
        };

        List<RunResult> results = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<RunResult>> futures = List.of(pool.submit(restart), pool.submit(restart));
            for (Future<RunResult> future : futures) {
                results.add(future.get(WAIT_SECONDS, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        results.stream()
                .filter(result -> result.status() == RunStatus.STARTED)
                .forEach(result -> startedExecutionIds.add(result.jobExecutionId()));

        assertThat(results).extracting(RunResult::status)
                .containsExactlyInAnyOrder(RunStatus.STARTED, RunStatus.ALREADY_RUNNING);
        assertThat(executionCount(jdbcTemplate, IngestJobNames.TRANSACTION_SYNC, runKey))
                .isEqualTo(executionsBefore + 1);

        release.countDown();
        assertThat(awaitFinished(jobExplorer, startedExecutionIds.get(0)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
    }

    /** 모든 실거래 조회가 {@link #release}까지 기다린다. 돌려준 래치는 첫 조회가 들어오면 열린다. */
    private CountDownLatch blockTradeFetch() {
        CountDownLatch entered = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            awaitRelease();
            return new TradeFetchResult(List.of(), 0, 1);
        }).when(tradeClient).fetch(anyString(), anyString());
        return entered;
    }

    private void awaitRelease() throws InterruptedException {
        if (!release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("테스트 지연 mock이 풀리지 않았습니다.");
        }
    }

    private String failedTransactionRun() throws Exception {
        String runKey = nextRunKey();
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        )).when(tradeClient).fetch(anyString(), anyString());
        JobExecution execution = jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", runKey)
                .addString("fromYm", SEP)
                .addString("toYm", SEP)
                .toJobParameters());
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
        return runKey;
    }

    private String failedApartmentRun() throws Exception {
        String runKey = nextRunKey();
        doThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "단지목록 API", "22"
        )).when(listClient).findBySigunguCode(anyString());
        JobExecution execution = jobLauncher.run(apartmentSyncJob, new JobParametersBuilder()
                .addString("runKey", runKey)
                .toJobParameters());
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        doReturn(List.of()).when(listClient).findBySigunguCode(anyString());
        return runKey;
    }

    private static String nextRunKey() {
        return "20261021_%03d".formatted(300 + RUN_SEQUENCE.incrementAndGet());
    }
}
