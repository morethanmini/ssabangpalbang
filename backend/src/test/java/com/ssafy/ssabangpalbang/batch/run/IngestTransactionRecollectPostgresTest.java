package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionRecollectService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.TransactionRecollectRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionRecollectResponse;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.ssafy.ssabangpalbang.batch.run.IngestRunTestSupport.awaitFinished;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * S15P31F104-207 원문 보완 재수집({@code POST /api/v1/admin/apartment/transactions/recollect}의 서비스·{@link IngestJobRunner#startTransactionRecollect})을
 * 실제 PostgreSQL에서 검증한다: 새 runKey로 지정 구·기간만 실거래 Job 실행(아파트 Job 없음), 실행 중 409, 수집 설정 밖 구 400.
 * 실거래 API 클라이언트는 mock이다(실제 공공데이터 API를 호출하지 않는다).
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
class IngestTransactionRecollectPostgresTest {

    private static final String GANGNAM = "11680";
    private static final String SEOCHO = "11650";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        IngestRunTestSupport.registerPostgres(registry, POSTGRES);
    }

    @Autowired
    private AdminTransactionRecollectService recollectService;

    @Autowired
    private JobExplorer jobExplorer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AptTradeClient tradeClient;

    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void setUp() {
        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
    }

    @AfterEach
    void cleanup() {
        release.countDown();
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_source_record");
    }

    @Test
    void 재수집은_새_runKey로_그_구_6개월_Partition만_실거래_Job으로_실행한다() throws Exception {
        TransactionRecollectResponse response = recollectService.recollect(
                new TransactionRecollectRequest(List.of(GANGNAM), "202107", "202112")
        );

        assertThat(response.runKey()).matches("\\d{8}_\\d{3}");
        JobExecution execution = awaitFinished(jobExplorer, response.jobExecutionId());
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(execution.getJobInstance().getJobName()).isEqualTo(IngestJobNames.TRANSACTION_SYNC);
        assertThat(execution.getJobParameters().getString("lawdCodes")).isEqualTo(GANGNAM);
        assertThat(jdbcTemplate.queryForList(
                "SELECT lawd_code || '_' || deal_ym FROM transaction_ingest_task WHERE run_key = ? ORDER BY deal_ym",
                String.class, response.runKey()
        )).containsExactly(
                "11680_202107", "11680_202108", "11680_202109", "11680_202110", "11680_202111", "11680_202112"
        );
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_ingest_task WHERE run_key = ?", Integer.class, response.runKey()
        )).as("아파트 Job은 돌리지 않는다").isZero();
        verify(tradeClient, never()).fetch(SEOCHO, "202107");
    }

    @Test
    void 적재_Job이_실행_중이면_409이고_새_실행을_만들지_않는다() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            release.await(30, TimeUnit.SECONDS);
            return new TradeFetchResult(List.of(), 0, 1);
        }).when(tradeClient).fetch(anyString(), anyString());
        TransactionRecollectResponse running = recollectService.recollect(
                new TransactionRecollectRequest(List.of(GANGNAM), "202109", "202109")
        );
        assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();

        Throwable thrown = catchThrowable(() -> recollectService.recollect(
                new TransactionRecollectRequest(List.of(SEOCHO), "202109", "202109")
        ));

        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING));
        release.countDown();
        assertThat(awaitFinished(jobExplorer, running.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transaction_ingest_task WHERE lawd_code = ? AND deal_ym = '202109'",
                Integer.class, SEOCHO
        )).isZero();
    }

    @Test
    void 수집_설정에_없는_구나_잘못된_기간은_400이다() {
        assertThat(catchThrowable(() -> recollectService.recollect(
                new TransactionRecollectRequest(List.of("26110"), "202107", "202112")
        ))).isInstanceOfSatisfying(BusinessException.class, exception -> {
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
            assertThat(exception.getData()).containsEntry("field", "lawdCodes");
        });
        assertThat(catchThrowable(() -> recollectService.recollect(
                new TransactionRecollectRequest(List.of(GANGNAM), "202112", "202107")
        ))).isInstanceOfSatisfying(BusinessException.class, exception -> {
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
            assertThat(exception.getData()).as("기간 오류만 fromYm").containsEntry("field", "fromYm");
        });
    }
}
