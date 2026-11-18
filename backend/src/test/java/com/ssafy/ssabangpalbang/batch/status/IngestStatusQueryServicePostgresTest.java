package com.ssafy.ssabangpalbang.batch.status;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.batch.run.IngestJobNames;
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
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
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

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * S15P31F104-163 수집 상태 조회를 실제 PostgreSQL(Flyway V39까지)에서 검증한다. 실행 이력은 실거래 Job을 mock 클라이언트로
 * 실제 실행해 만들고(실제 API 호출 없음), 실거래·결손·다른 지역 원장은 SQL로 넣는다. 값은 모두 가짜다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never",
        "batch.ingest.lawd-codes=11680",
        "dataload.request-delay-ms=0",
        "batch.ingest.transaction.retry-backoff-ms=0"
})
@ActiveProfiles("test")
@Testcontainers
class IngestStatusQueryServicePostgresTest {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final String GANGNAM = "11680";
    private static final String SEOCHO = "11650";
    private static final String SUCCESS_RUN_KEY = "20261020_001";
    private static final String FAILED_RUN_KEY = "20261021_001";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @Autowired
    private IngestStatusQueryService statusQueryService;

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    @Qualifier(TransactionSyncJobConfig.JOB_NAME)
    private Job transactionSyncJob;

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

    private String lastMonth;

    @BeforeEach
    void setUp() {
        lastMonth = YearMonth.now(ZoneId.of("Asia/Seoul")).minusMonths(1)
                .format(DateTimeFormatter.ofPattern("uuuuMM"));
        doReturn(new TradeFetchResult(List.of(), 0, 1)).when(tradeClient).fetch(anyString(), anyString());
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T163-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T163-%'");
        deleteIngestBatchMetadata();
    }

    @Test
    void 실행_이력이_없으면_빈_상태를_돌려준다() {
        IngestStatusResponse status = statusQueryService.getStatus(null);

        assertThat(status.latestDealDate()).isNull();
        assertThat(status.coveredFromYm()).isNull();
        assertThat(status.coveredToYm()).isNull();
        assertThat(status.lastSuccessByLawdMonth()).isEmpty();
        assertThat(status.latestRun()).isNull();
        assertThat(status.pendingGaps()).isEmpty();
    }

    @Test
    void 마지막_실행이_실패하면_마지막_성공_시각은_이전_성공_값이고_latestRun은_실패를_담는다() throws Exception {
        JobExecution success = runTransactionJob(SUCCESS_RUN_KEY);
        assertThat(success.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        OffsetDateTime successFinishedAt = ledgerFinishedAt(SUCCESS_RUN_KEY);

        doThrow(ExternalApiException.resultCode(ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"))
                .when(tradeClient).fetch(anyString(), anyString());
        JobExecution failed = runTransactionJob(FAILED_RUN_KEY);
        assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);

        IngestStatusResponse status = statusQueryService.getStatus(null);

        assertThat(status.lastSuccessByLawdMonth()).hasSize(1);
        IngestStatusResponse.LawdMonthSuccess success11680 = status.lastSuccessByLawdMonth().get(0);
        assertThat(success11680.lawdCode()).isEqualTo(GANGNAM);
        assertThat(success11680.dealYm()).isEqualTo(lastMonth);
        assertThat(success11680.finishedAt()).isNotNull();
        assertThat(success11680.finishedAt().isEqual(successFinishedAt)).isTrue();
        assertThat(success11680.finishedAt().getOffset()).isEqualTo(KST);
        assertThat(status.coveredFromYm()).isEqualTo(lastMonth);
        assertThat(status.coveredToYm()).isEqualTo(lastMonth);

        IngestStatusResponse.LatestRun latestRun = status.latestRun();
        assertThat(latestRun).isNotNull();
        assertThat(latestRun.runKey()).isEqualTo(FAILED_RUN_KEY);
        assertThat(latestRun.transactionStatus()).isEqualTo("FAILED");
        assertThat(latestRun.apartmentStatus()).isNull();
        assertThat(latestRun.failedPartitions()).isEqualTo(1);
        assertThat(latestRun.startedAt()).isNotNull();
        assertThat(latestRun.finishedAt()).isNotNull().isAfterOrEqualTo(latestRun.startedAt());
        assertThat(latestRun.startedAt().getOffset()).isEqualTo(KST);
    }

    @Test
    void 실행_중인_runKey는_종료_시각이_없다() throws Exception {
        jobRepository.createJobExecution(IngestJobNames.TRANSACTION_SYNC, new JobParametersBuilder()
                .addString("runKey", "20261022_001")
                .addString("fromYm", lastMonth)
                .addString("toYm", lastMonth)
                .toJobParameters());

        IngestStatusResponse.LatestRun latestRun = statusQueryService.getStatus(null).latestRun();

        assertThat(latestRun.runKey()).isEqualTo("20261022_001");
        assertThat(latestRun.transactionStatus()).isEqualTo("STARTING");
        assertThat(latestRun.startedAt()).isNotNull();
        assertThat(latestRun.finishedAt()).isNull();
        assertThat(latestRun.failedPartitions()).isZero();
    }

    @Test
    void 이전_runKey를_나중에_재시작해도_latestRun은_가장_큰_runKey다() throws Exception {
        JobExecution today = runTransactionJob(FAILED_RUN_KEY);
        assertThat(today.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        // 어제 runKey의 실행이 오늘 실행보다 나중에 등록된다(재시작 등).
        jobRepository.createJobExecution(IngestJobNames.TRANSACTION_SYNC, new JobParametersBuilder()
                .addString("runKey", SUCCESS_RUN_KEY)
                .addString("fromYm", lastMonth)
                .addString("toYm", lastMonth)
                .toJobParameters());

        IngestStatusResponse.LatestRun latestRun = statusQueryService.getStatus(null).latestRun();

        assertThat(latestRun.runKey()).as("등록 순서가 아니라 runKey 순서").isEqualTo(FAILED_RUN_KEY);
        assertThat(latestRun.transactionStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void 지역_필터와_정렬_최신_거래일_해제_제외_PENDING_결손_사유별_건수() {
        doneTask("20261019_001", SEOCHO, "202608", "2026-10-19T04:30:00+09:00");
        doneTask("20261019_001", GANGNAM, "202609", "2026-10-19T04:20:00+09:00");
        doneTask("20261020_001", GANGNAM, "202609", "2026-10-20T04:20:00+09:00");
        doneTask("20261019_001", GANGNAM, "202607", "2026-10-19T04:10:00+09:00");
        failedTask("20261021_001", GANGNAM, "202610");

        long apartmentId = apartment();
        transaction(apartmentId, "T163-1|2026-09-15", LocalDate.of(2026, 9, 15), false);
        transaction(apartmentId, "T163-1|2026-09-30", LocalDate.of(2026, 9, 30), true);

        gap("T163-G1", "APARTMENT_NOT_FOUND", false);
        gap("T163-G2", "APARTMENT_NOT_FOUND", false);
        gap("T163-G3", "AMBIGUOUS_MATCH", false);
        gap("T163-G4", "APARTMENT_NOT_FOUND", true);

        IngestStatusResponse all = statusQueryService.getStatus(null);
        IngestStatusResponse seocho = statusQueryService.getStatus(SEOCHO);

        assertThat(all.lastSuccessByLawdMonth())
                .extracting(IngestStatusResponse.LawdMonthSuccess::lawdCode, IngestStatusResponse.LawdMonthSuccess::dealYm)
                .containsExactly(
                        tuple(SEOCHO, "202608"),
                        tuple(GANGNAM, "202607"),
                        tuple(GANGNAM, "202609")
                );
        assertThat(all.lastSuccessByLawdMonth().get(2).finishedAt())
                .as("같은 지역·월이면 가장 늦은 성공 시각")
                .isEqualTo(OffsetDateTime.parse("2026-10-20T04:20:00+09:00"));
        assertThat(seocho.lastSuccessByLawdMonth())
                .extracting(IngestStatusResponse.LawdMonthSuccess::lawdCode)
                .containsExactly(SEOCHO);
        assertThat(all.coveredFromYm()).isEqualTo("202607");
        assertThat(all.coveredToYm()).as("FAILED 원장(202610)은 수집 범위에 넣지 않는다").isEqualTo("202609");
        assertThat(seocho.coveredFromYm()).as("수집 범위는 지역 필터와 무관하다").isEqualTo("202607");

        assertThat(all.latestDealDate()).as("해제 거래는 제외").isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(all.pendingGaps()).containsExactly(
                Map.entry("AMBIGUOUS_MATCH", 1L),
                Map.entry("APARTMENT_NOT_FOUND", 2L)
        );
    }

    private JobExecution runTransactionJob(String runKey) throws Exception {
        return jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", runKey)
                .addString("fromYm", lastMonth)
                .addString("toYm", lastMonth)
                .toJobParameters());
    }

    private OffsetDateTime ledgerFinishedAt(String runKey) {
        return jdbcTemplate.queryForObject(
                "SELECT finished_at FROM transaction_ingest_task WHERE run_key = ? AND lawd_code = ?",
                OffsetDateTime.class, runKey, GANGNAM);
    }

    private void doneTask(String runKey, String lawdCode, String dealYm, String finishedAt) {
        jdbcTemplate.update("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status, started_at, finished_at)
                VALUES (?, ?, ?, 'DONE', ?::timestamptz - interval '1 minute', ?::timestamptz)
                """, runKey, lawdCode, dealYm, finishedAt, finishedAt);
    }

    private void failedTask(String runKey, String lawdCode, String dealYm) {
        jdbcTemplate.update("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status, started_at, finished_at)
                VALUES (?, ?, ?, 'FAILED', now(), now())
                """, runKey, lawdCode, dealYm);
    }

    private long apartment() {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude
                ) VALUES ('T163-0001', '상태조회단지', '서울특별시 강남구 백육십삼로 1', '11680', '역삼동',
                          '1168010100', 127.03, 37.50)
                RETURNING id
                """, Long.class);
    }

    private void transaction(long apartmentId, String dedupKey, LocalDate dealDate, boolean canceled) {
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, exclusive_area, price, floor, is_canceled, dedup_key, apt_seq, apt_dong
                ) VALUES (?, ?, 84.96, 285000, 12, ?, ?, 'T163-1', '')
                """, apartmentId, dealDate, canceled, dedupKey);
    }

    private void gap(String gapKey, String reasonCode, boolean resolved) {
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, gap_key, payload, reason_code, status, resolved_at, resolved_by)
                VALUES ('TRANSACTION', ?, '{}'::jsonb, ?, ?, ?, ?)
                """,
                gapKey, reasonCode,
                resolved ? "RESOLVED" : "PENDING",
                resolved ? OffsetDateTime.now() : null,
                resolved ? "BATCH" : null);
    }

    private void deleteIngestBatchMetadata() {
        for (String jobName : IngestJobNames.ALL) {
            String executionIds = """
                    SELECT e.JOB_EXECUTION_ID FROM BATCH_JOB_EXECUTION e
                    JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID = e.JOB_INSTANCE_ID
                    WHERE i.JOB_NAME = ?
                    """;
            String stepIds = "SELECT STEP_EXECUTION_ID FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID IN ("
                    + executionIds + ")";
            jdbcTemplate.update("DELETE FROM BATCH_STEP_EXECUTION_CONTEXT WHERE STEP_EXECUTION_ID IN (" + stepIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID IN (" + executionIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM BATCH_JOB_EXECUTION_CONTEXT WHERE JOB_EXECUTION_ID IN (" + executionIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM BATCH_JOB_EXECUTION_PARAMS WHERE JOB_EXECUTION_ID IN (" + executionIds + ")",
                    jobName);
            jdbcTemplate.update("""
                    DELETE FROM BATCH_JOB_EXECUTION WHERE JOB_INSTANCE_ID IN (
                        SELECT JOB_INSTANCE_ID FROM BATCH_JOB_INSTANCE WHERE JOB_NAME = ?
                    )
                    """, jobName);
            jdbcTemplate.update("DELETE FROM BATCH_JOB_INSTANCE WHERE JOB_NAME = ?", jobName);
        }
    }
}
