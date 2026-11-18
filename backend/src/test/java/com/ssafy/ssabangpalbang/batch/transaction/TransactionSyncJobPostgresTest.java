package com.ssafy.ssabangpalbang.batch.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.ResourceAccessException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ssafy.ssabangpalbang.batch.transaction.TradeItemFixture.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-160 TransactionSyncJob 인수 조건과 161 마지막 Step(결손 재처리) 실행 조건을 실제 PostgreSQL(Flyway V39까지)에서
 * 검증한다.
 * 실거래 API 클라이언트는 mock이다(실제 공공데이터 API를 호출하지 않는다). 응답 값은 모두 가짜다.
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
class TransactionSyncJobPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String GANGNAM = "11680";
    private static final String SEOCHO = "11650";
    private static final String DEAL_YM = "202609";
    private static final int MATCHED = 231;
    private static final int UNMATCHED = 6;
    private static final String LEAKY_URL_MESSAGE = "I/O error on GET request for "
            + "\"https://apis.data.go.kr/1613000/RTMSDataSvcAptTradeDev/getRTMSDataSvcAptTradeDev"
            + "?serviceKey=TEST-SECRET-KEY&LAWD_CD=11680\": Read timed out";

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
    private JobLauncher jobLauncher;

    @Autowired
    @Qualifier(TransactionSyncJobConfig.JOB_NAME)
    private Job transactionSyncJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AptTradeClient tradeClient;

    private final List<Long> apartmentIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(tradeClient.fetch(anyString(), anyString())).thenReturn(new TradeFetchResult(List.of(), 0, 1));
        for (int number = 1; number <= MATCHED; number++) {
            apartmentIds.add(jdbcTemplate.queryForObject("""
                    INSERT INTO apartment (
                        complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude
                    ) VALUES (?, ?, ?, '11680', '역삼동', '1168010100', 127.03, 37.50)
                    RETURNING id
                    """, Long.class,
                    "T160J-%04d".formatted(number), "백육십단지" + number, "서울특별시 강남구 백육십로 " + number
            ));
        }
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM ingest_exclusion_rule");
        jdbcTemplate.update("DELETE FROM transaction_source_record");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T160J-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T160J-%'");
        apartmentIds.clear();
    }

    @Test
    void 정상_수집은_231행_결손_6행_원장_DONE이고_빈_월은_DONE_0건이다() throws Exception {
        givenTrades(GANGNAM, standardTrades());
        int apartmentsBefore = apartmentCount();

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactionCount()).isEqualTo(MATCHED);
        assertThat(pendingGapCount()).isEqualTo(UNMATCHED);
        assertThat(task(execution, GANGNAM)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 237)
                .containsEntry("matched_count", 231)
                .containsEntry("gap_count", 6)
                .containsEntry("inserted_count", 231)
                .containsEntry("updated_count", 0)
                .containsEntry("page_count", 1)
                .containsEntry("job_execution_id", execution.getId());
        assertThat(task(execution, SEOCHO)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 0)
                .containsEntry("matched_count", 0)
                .containsEntry("gap_count", 0)
                .containsEntry("page_count", 1);
        assertThat(jdbcTemplate.queryForList("""
                SELECT DISTINCT reason_code, task_type FROM ingest_gap WHERE status = 'PENDING'
                """)).singleElement().isEqualTo(Map.of(
                "reason_code", "APARTMENT_NOT_FOUND", "task_type", "TRANSACTION_INGEST"
        ));
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM apartment_transaction
                WHERE apt_seq LIKE 'T160J-%' AND match_method = 'ROAD_ADDRESS' AND matcher_version = 'match-v2'
                """, Integer.class)).isEqualTo(MATCHED);
        assertThat(apartmentCount()).as("미매칭 거래로 apartment 행을 만들지 않는다").isEqualTo(apartmentsBefore);
    }

    @Test
    void 같은_응답을_새_runKey로_재수집하면_실거래는_변경이_없고_결손은_PENDING_그대로_last_seen_at이_갱신된다() throws Exception {
        givenTrades(GANGNAM, standardTrades());
        run();
        List<Map<String, Object>> before = transactionRows();
        Timestamp firstSeen = lastSeen();

        JobExecution second = run();

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(second, GANGNAM)).containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 0)
                .containsEntry("matched_count", 231)
                .containsEntry("gap_count", 6);
        assertThat(transactionRows()).isEqualTo(before);
        assertThat(pendingGapCount()).isEqualTo(UNMATCHED);
        assertThat(lastSeen()).isAfter(firstSeen);
    }

    @Test
    void 가격만_바뀌면_같은_행을_갱신하고_행_수는_그대로다() throws Exception {
        List<AptTradeItem> trades = standardTrades();
        givenTrades(GANGNAM, trades);
        run();
        trades.set(0, matchedTrade(1).dealAmount("280,000").build());
        givenTrades(GANGNAM, trades);

        JobExecution second = run();

        assertThat(task(second, GANGNAM)).containsEntry("updated_count", 1).containsEntry("inserted_count", 0);
        assertThat(transactionCount()).isEqualTo(MATCHED);
        assertThat(transaction("T160J-1").get("price")).isEqualTo(280_000L);
    }

    @Test
    void 해제로_다시_오면_is_canceled와_canceled_date를_갱신하고_해제일이_이상하면_NULL이다() throws Exception {
        List<AptTradeItem> trades = standardTrades();
        givenTrades(GANGNAM, trades);
        run();
        trades.set(0, matchedTrade(1).canceled("O", "26.09.20").build());
        trades.set(1, matchedTrade(2).canceled("O", "??").build());
        givenTrades(GANGNAM, trades);

        JobExecution second = run();

        assertThat(task(second, GANGNAM)).containsEntry("updated_count", 2).containsEntry("gap_count", 6);
        assertThat(transaction("T160J-1")).containsEntry("is_canceled", true)
                .containsEntry("canceled_date", Date.valueOf(LocalDate.of(2026, 9, 20)));
        assertThat(transaction("T160J-2")).containsEntry("is_canceled", true)
                .containsEntry("canceled_date", null);
    }

    @Test
    void 미매칭_거래에_수동_규칙을_추가하면_MANUAL_RULE로_저장되고_결손이_BATCH로_해결된다() throws Exception {
        givenTrades(GANGNAM, standardTrades());
        run();
        long target = apartmentIds.get(0);
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('T160J-U1', '', ?)",
                target
        );

        JobExecution second = run();

        assertThat(transaction("T160J-U1")).containsEntry("apartment_id", target)
                .containsEntry("match_method", "MANUAL_RULE");
        Map<String, Object> resolved = jdbcTemplate.queryForMap("""
                SELECT status, resolved_by, resolved_at FROM ingest_gap WHERE gap_key LIKE 'T160J-U1|%'
                """);
        assertThat(resolved).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        assertThat(resolved.get("resolved_at")).isNotNull();
        assertThat(pendingGapCount()).isEqualTo(UNMATCHED - 1);
        assertThat(task(second, GANGNAM)).containsEntry("matched_count", 232)
                .containsEntry("inserted_count", 1)
                .containsEntry("gap_count", 5);
    }

    @Test
    void 재수집_때_수동_규칙으로_매칭이_바뀌면_apartment_id도_갱신한다() throws Exception {
        givenTrades(GANGNAM, standardTrades());
        run();
        long original = (Long) transaction("T160J-1").get("apartment_id");
        long other = apartmentIds.get(9);
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('T160J-1', '', ?)",
                other
        );

        JobExecution second = run();

        assertThat(original).isEqualTo(apartmentIds.get(0));
        assertThat(transaction("T160J-1")).containsEntry("apartment_id", other)
                .containsEntry("match_method", "MANUAL_RULE");
        assertThat(task(second, GANGNAM)).containsEntry("updated_count", 1);
    }

    @Test
    void totalCount_1350이면_fetched_1350_page_count_2다() throws Exception {
        List<AptTradeItem> trades = new ArrayList<>();
        for (int index = 0; index < 1350; index++) {
            trades.add(matchedTrade(index % MATCHED + 1).floor(Integer.toString(index / MATCHED + 1)).build());
        }
        when(tradeClient.fetch(GANGNAM, DEAL_YM)).thenReturn(new TradeFetchResult(trades, 1350, 2));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(execution, GANGNAM)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 1350)
                .containsEntry("matched_count", 1350)
                .containsEntry("inserted_count", 1350)
                .containsEntry("page_count", 2);
        assertThat(transactionCount()).isEqualTo(1350);
    }

    @Test
    void 페이지를_다_읽었는데_건수가_모자라면_Partition_FAILED이고_결손은_없다() throws Exception {
        when(tradeClient.fetch(GANGNAM, DEAL_YM)).thenThrow(ExternalApiException.invalidResponse(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "건수 불일치(totalCount=1350, fetched=1000, pages=2)"
        ));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(tradeClient, times(1)).fetch(GANGNAM, DEAL_YM);
        assertThat(task(execution, GANGNAM)).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "EXTERNAL_API_FAILED")
                .containsEntry("fetched_count", 0);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class)).isZero();
        assertThat(transactionCount()).isZero();
    }

    @Test
    void 타임아웃이_재시도_끝에_실패하면_그_Partition만_FAILED이고_서비스_키가_남지_않는다() throws Exception {
        when(tradeClient.fetch(GANGNAM, DEAL_YM)).thenThrow(ExternalApiException.from(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", new ResourceAccessException(LEAKY_URL_MESSAGE)
        ));
        givenTrades(SEOCHO, List.of(trade().aptSeq("T160J-S1").sigunguCode(SEOCHO).build()));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(tradeClient, times(3)).fetch(GANGNAM, DEAL_YM);
        Map<String, Object> failed = task(execution, GANGNAM);
        assertThat(failed).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "EXTERNAL_API_FAILED")
                .containsEntry("gap_count", 0);
        assertThat((String) failed.get("last_error_message"))
                .isNotBlank()
                .doesNotContain("serviceKey")
                .doesNotContain("TEST-SECRET-KEY");
        assertThat(task(execution, SEOCHO)).containsEntry("status", "DONE").containsEntry("fetched_count", 1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ingest_gap WHERE payload::text LIKE '%TEST-SECRET-KEY%'
                """, Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM batch_step_execution
                WHERE exit_message LIKE '%serviceKey%' OR exit_message LIKE '%TEST-SECRET-KEY%'
                """, Integer.class)).isZero();
    }

    @Test
    void 한도_초과_resultCode_22는_재시도하지_않고_FAILED다() throws Exception {
        when(tradeClient.fetch(GANGNAM, DEAL_YM)).thenThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        ));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(tradeClient, times(1)).fetch(GANGNAM, DEAL_YM);
        assertThat(task(execution, GANGNAM)).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "EXTERNAL_API_FAILED");
    }

    @Test
    void 키_필수값_누락은_RAW_키_INVALID_FIELD_숫자_파싱_실패는_PARSE_ERROR_결손이다() throws Exception {
        givenTrades(GANGNAM, List.of(
                matchedTrade(1).aptSeq(null).build(),
                matchedTrade(2).dealDay(null).build(),
                matchedTrade(3).dealAmount("abc").build()
        ));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactionCount()).isZero();
        List<Map<String, Object>> gaps = jdbcTemplate.queryForList("""
                SELECT reason_code, gap_key FROM ingest_gap WHERE status = 'PENDING' ORDER BY reason_code, gap_key
                """);
        assertThat(gaps).hasSize(3);
        assertThat(gaps.subList(0, 2)).allSatisfy(gap -> {
            assertThat(gap.get("reason_code")).isEqualTo("INVALID_FIELD");
            assertThat((String) gap.get("gap_key")).startsWith("RAW:").hasSize(68);
        });
        assertThat(gaps.get(2)).containsEntry("reason_code", "PARSE_ERROR")
                .containsEntry("gap_key", "T160J-3|2026-09-15|84.96|12|101");
        assertThat(task(execution, GANGNAM)).containsEntry("fetched_count", 3)
                .containsEntry("matched_count", 0)
                .containsEntry("gap_count", 3);
    }

    @Test
    void 같은_Chunk에_같은_dedup_key가_2건이면_1행만_저장하고_matched는_2이며_응답_순서가_바뀌어도_값이_같다() throws Exception {
        AptTradeItem high = matchedTrade(1).dealAmount("285,000").build();
        AptTradeItem low = matchedTrade(1).dealAmount("280,000").area("84.9588").build();
        givenTrades(GANGNAM, List.of(low, high));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactionCount()).isEqualTo(1);
        assertThat(transaction("T160J-1").get("price")).as("해제되지 않은 거래 중 가격이 큰 거래가 남는다")
                .isEqualTo(285_000L);
        assertThat(task(execution, GANGNAM)).containsEntry("fetched_count", 2)
                .containsEntry("matched_count", 2)
                .containsEntry("inserted_count", 1)
                .containsEntry("updated_count", 0);

        givenTrades(GANGNAM, List.of(high, low));
        JobExecution reordered = run();

        assertThat(transaction("T160J-1").get("price")).isEqualTo(285_000L);
        assertThat(task(reordered, GANGNAM)).containsEntry("matched_count", 2)
                .containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 0);
    }

    @Test
    void 쌍둥이_거래가_Chunk_경계에_걸려도_Partition_단위로_정해져_재수집해도_updated가_생기지_않는다() throws Exception {
        String twinKey = "T160J-1|2026-09-15|84.96|99|101";
        AptTradeItem high = matchedTrade(1).floor("99").dealAmount("285,000").build();
        AptTradeItem low = matchedTrade(1).floor("99").dealAmount("280,000").area("84.9588").build();
        List<AptTradeItem> trades = new ArrayList<>();
        // 서로 다른 키 999건 뒤에 쌍둥이 2건: 기본 chunk-size 1000이라 1,000번째와 1,001번째가 서로 다른 Chunk다.
        for (int index = 0; index < 999; index++) {
            trades.add(matchedTrade(index % MATCHED + 1).floor(Integer.toString(index / MATCHED + 1)).build());
        }
        trades.add(low);
        trades.add(high);
        givenTrades(GANGNAM, trades);

        JobExecution first = run();

        assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(first, GANGNAM)).containsEntry("fetched_count", 1001)
                .containsEntry("matched_count", 1001)
                .containsEntry("inserted_count", 1000)
                .containsEntry("updated_count", 0);
        assertThat(transactionCount()).isEqualTo(1000);
        assertThat(priceOf(twinKey)).isEqualTo(285_000L);

        trades.set(999, high);
        trades.set(1000, low);
        givenTrades(GANGNAM, trades);
        JobExecution reordered = run();

        assertThat(task(reordered, GANGNAM)).containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 0);
        assertThat(priceOf(twinKey)).isEqualTo(285_000L);
    }

    @Test
    void 잘못된_기간이면_Job_시작을_거부한다() {
        assertThatThrownBy(() -> jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", nextRunKey())
                .addString("fromYm", "202610")
                .addString("toYm", "202601")
                .toJobParameters()
        )).isInstanceOf(JobParametersInvalidException.class);
        assertThatThrownBy(() -> jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", nextRunKey())
                .addString("fromYm", "209901")
                .addString("toYm", "209901")
                .toJobParameters()
        )).isInstanceOf(JobParametersInvalidException.class);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM transaction_ingest_task", Integer.class))
                .isZero();
    }

    @Test
    void 모든_Partition이_성공하면_마지막에_결손_재처리_Step이_돌아_수집_범위_밖_월의_결손을_해결하고_이번_실행의_수집_결손은_건너뛴다()
            throws Exception {
        givenTrades(GANGNAM, standardTrades());
        long target = apartmentIds.get(0);
        long oldGap = oldMonthGap("T160J-OLD");
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('T160J-OLD', '', ?)",
                target
        );

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        StepExecution reprocessStep = step(execution, TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        assertThat(reprocessStep.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(reprocessStep.getReadCount()).isEqualTo(1);
        assertThat(reprocessStep.getWriteCount()).isEqualTo(1);
        assertThat(reprocessStep.getFilterCount()).isZero();
        assertThat(reprocessStep.getExecutionContext().getInt("gapReprocess.resolved")).isEqualTo(1);
        assertThat(reprocessStep.getExecutionContext().getInt("gapReprocess.targeted")).isEqualTo(1);
        assertThat(transaction("T160J-OLD")).containsEntry("apartment_id", target)
                .containsEntry("match_method", "MANUAL_RULE")
                .containsEntry("deal_date", Date.valueOf(LocalDate.of(2019, 1, 15)));
        assertThat(jdbcTemplate.queryForMap("SELECT status, resolved_by FROM ingest_gap WHERE id = ?", oldGap))
                .containsEntry("status", "RESOLVED")
                .containsEntry("resolved_by", "BATCH");
        assertThat(jdbcTemplate.queryForList("""
                SELECT retry_count FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                """, Integer.class)).as("이번 실행이 기록한 결손은 재처리하지 않는다").hasSize(UNMATCHED).containsOnly(0);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ingest_gap
                WHERE data_type = 'TRANSACTION' AND status = 'PENDING' AND last_retried_at IS NOT NULL
                """, Integer.class)).isZero();
        assertThat(task(execution, GANGNAM)).as("원장 카운터는 수집분만 센다")
                .containsEntry("inserted_count", MATCHED)
                .containsEntry("gap_count", UNMATCHED);
    }

    @Test
    void 이전_실행이_기록한_결손은_다음_실행이_재관측하지_않으면_마지막_Step에서_재처리되고_재관측하면_다시_빠진다() throws Exception {
        givenTrades(GANGNAM, standardTrades());
        run();

        givenTrades(GANGNAM, List.of());
        JobExecution notObserved = run();

        StepExecution retried = step(notObserved, TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        assertThat(retried.getReadCount()).isEqualTo(UNMATCHED);
        assertThat(retried.getWriteCount()).isZero();
        assertThat(retried.getFilterCount()).isEqualTo(UNMATCHED);
        assertThat(jdbcTemplate.queryForList("""
                SELECT retry_count FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                """, Integer.class)).hasSize(UNMATCHED).containsOnly(1);

        givenTrades(GANGNAM, standardTrades());
        JobExecution reobserved = run();

        StepExecution skipped = step(reobserved, TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        assertThat(skipped.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(skipped.getReadCount()).as("재관측하면 task_id가 이번 실행 원장으로 바뀌어 빠진다").isZero();
        assertThat(jdbcTemplate.queryForList("""
                SELECT retry_count FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                """, Integer.class)).hasSize(UNMATCHED).containsOnly(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ingest_gap g
                JOIN transaction_ingest_task t ON t.id = g.task_id
                WHERE g.data_type = 'TRANSACTION' AND g.status = 'PENDING' AND t.job_execution_id = ?
                """, Integer.class, reobserved.getId())).isEqualTo(UNMATCHED);
    }

    @Test
    void Partition이_하나라도_실패하면_결손_재처리_Step은_실행되지_않는다() throws Exception {
        when(tradeClient.fetch(GANGNAM, DEAL_YM)).thenThrow(ExternalApiException.resultCode(
                ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        ));
        long oldGap = oldMonthGap("T160J-OLD");
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('T160J-OLD', '', ?)",
                apartmentIds.get(0)
        );

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(execution.getStepExecutions()).extracting(StepExecution::getStepName)
                .doesNotContain(TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        assertThat(jdbcTemplate.queryForMap("SELECT status, retry_count FROM ingest_gap WHERE id = ?", oldGap))
                .containsEntry("status", "PENDING")
                .containsEntry("retry_count", 0);
        assertThat(transactionCount()).isZero();
    }

    @Test
    void 결손_재처리_묶음이_DB_오류면_Step과_Job이_FAILED다() throws Exception {
        long oldGap = oldMonthGap("T160J-OLD");
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('T160J-OLD', '', ?)",
                apartmentIds.get(0)
        );
        // 테스트용 제약 위반 주입: 재처리의 결손 RESOLVED 갱신만 실패한다.
        jdbcTemplate.execute("""
                ALTER TABLE ingest_gap
                    ADD CONSTRAINT ck_test_161_job_fail CHECK (NOT (status = 'RESOLVED' AND gap_key LIKE 'T160J-OLD|%'))
                    NOT VALID
                """);
        JobExecution execution;
        try {
            execution = run();
        } finally {
            jdbcTemplate.execute("ALTER TABLE ingest_gap DROP CONSTRAINT ck_test_161_job_fail");
        }

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        StepExecution reprocessStep = step(execution, TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        assertThat(reprocessStep.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(reprocessStep.getExecutionContext().getInt("gapReprocess.failedWithError")).isEqualTo(1);
        assertThat(step(execution, TransactionSyncJobConfig.MANAGER_STEP_NAME).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM ingest_gap WHERE id = ?", String.class, oldGap))
                .isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = 'T160J-OLD'", Integer.class
        )).isZero();
    }

    // ---------------------------------------------------------------------
    // S15P31F104-207: 원문 보관, 제외 규칙, lawdCodes
    // ---------------------------------------------------------------------

    @Test
    void 같은_Partition을_두_번_수집하면_원문_행_수는_항목_수와_같고_seen_count는_2다() throws Exception {
        givenTrades(GANGNAM, standardTrades());
        JobExecution first = run();
        JobExecution second = run();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transaction_source_record WHERE gap_key LIKE 'T160J-%'", Integer.class
        )).isEqualTo(MATCHED + UNMATCHED);
        assertThat(jdbcTemplate.queryForList(
                "SELECT DISTINCT seen_count FROM transaction_source_record WHERE gap_key LIKE 'T160J-%'", Integer.class
        )).containsExactly(2);
        assertThat(jdbcTemplate.queryForList("""
                SELECT DISTINCT first_seen_run_key || '>' || last_seen_run_key
                FROM transaction_source_record WHERE gap_key LIKE 'T160J-%'
                """, String.class)).containsExactly(
                first.getJobParameters().getString("runKey") + ">" + second.getJobParameters().getString("runKey")
        );
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM transaction_source_record
                WHERE gap_key LIKE 'T160J-U%' AND dedup_key = gap_key AND lawd_code = '11680' AND deal_ym = '202609'
                """, Integer.class)).as("결손 거래 원문도 보관한다").isEqualTo(UNMATCHED);
    }

    @Test
    void 단지_제외_규칙의_거래는_결손_저장_없이_excluded_count로만_세고_원장_불변식을_지킨다() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO ingest_exclusion_rule (scope, apt_seq, apt_dong, reason, created_by)
                VALUES ('COMPLEX', 'T160J-U1', '', '테스트 제외', 'ADMIN:0'),
                       ('COMPLEX', 'T160J-1', '', '매칭되는 단지도 제외', 'ADMIN:0')
                """);
        givenTrades(GANGNAM, standardTrades());

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(execution, GANGNAM)).containsEntry("fetched_count", 237)
                .containsEntry("matched_count", MATCHED - 1)
                .containsEntry("gap_count", UNMATCHED - 1)
                .containsEntry("excluded_count", 2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE gap_key LIKE 'T160J-U1|%'", Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = 'T160J-1'", Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transaction_source_record WHERE gap_key LIKE 'T160J-U1|%' OR gap_key LIKE 'T160J-1|%'",
                Integer.class
        )).as("제외된 거래의 원문은 보관한다").isEqualTo(2);
    }

    @Test
    void lawdCodes를_주면_그_구만_Partition을_만든다() throws Exception {
        givenTrades(GANGNAM, standardTrades());
        String runKey = nextRunKey();

        JobExecution execution = jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", runKey)
                .addString("fromYm", "202608")
                .addString("toYm", DEAL_YM)
                .addString("lawdCodes", GANGNAM)
                .toJobParameters());

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForList(
                "SELECT lawd_code || '_' || deal_ym FROM transaction_ingest_task WHERE run_key = ? ORDER BY deal_ym",
                String.class, runKey
        )).containsExactly("11680_202608", "11680_202609");
        verify(tradeClient, times(0)).fetch(SEOCHO, DEAL_YM);
    }

    @Test
    void lawdCodes_형식이_틀리면_Job_파라미터_검증에서_거부한다() {
        assertThatThrownBy(() -> jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", nextRunKey())
                .addString("fromYm", DEAL_YM)
                .addString("toYm", DEAL_YM)
                .addString("lawdCodes", "11680,1165")
                .toJobParameters())).isInstanceOf(JobParametersInvalidException.class);
    }

    /** 수집 범위(202609) 밖인 2019-01 계약 거래의 미매칭 결손. payload는 160 Writer와 같은 형식이다. */
    private long oldMonthGap(String aptSeq) throws Exception {
        Map<String, String> payload = new TreeMap<>(TradeNormalizer.payload(
                trade().aptSeq(aptSeq).aptName("옛미등록").road("없는길", "00099").dealMonth("1").build()
        ));
        payload.put("dealYear", "2019");
        return jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code, matcher_version)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, CAST(? AS jsonb), 'APARTMENT_NOT_FOUND', 'match-v1')
                RETURNING id
                """, Long.class, aptSeq + "|2019-01-15|84.96|12|101", new ObjectMapper().writeValueAsString(payload));
    }

    private static StepExecution step(JobExecution execution, String stepName) {
        return execution.getStepExecutions().stream()
                .filter(step -> step.getStepName().equals(stepName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Step이 실행되지 않았습니다: " + stepName));
    }

    private JobExecution run() throws Exception {
        return jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", nextRunKey())
                .addString("fromYm", DEAL_YM)
                .addString("toYm", DEAL_YM)
                .toJobParameters());
    }

    private static String nextRunKey() {
        return "20261020_%03d".formatted(RUN_SEQUENCE.incrementAndGet());
    }

    private void givenTrades(String lawdCode, List<AptTradeItem> trades) {
        when(tradeClient.fetch(lawdCode, DEAL_YM)).thenReturn(new TradeFetchResult(trades, trades.size(), 1));
    }

    /** 231건 매칭(백육십로 1~231) + 6건 미매칭(K-apt 미등록 가정). */
    private static List<AptTradeItem> standardTrades() {
        List<AptTradeItem> trades = new ArrayList<>();
        for (int number = 1; number <= MATCHED; number++) {
            trades.add(matchedTrade(number).build());
        }
        for (int number = 1; number <= UNMATCHED; number++) {
            trades.add(trade()
                    .aptSeq("T160J-U" + number)
                    .aptName("미등록" + number + "호")
                    .road("없는길", "%05d".formatted(number))
                    .build());
        }
        return trades;
    }

    private static TradeItemFixture matchedTrade(int number) {
        return trade()
                .aptSeq("T160J-" + number)
                .aptName("백육십단지" + number)
                .road("백육십로", "%05d".formatted(number));
    }

    private Map<String, Object> task(JobExecution execution, String lawdCode) {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM transaction_ingest_task WHERE run_key = ? AND lawd_code = ? AND deal_ym = ?",
                execution.getJobParameters().getString("runKey"), lawdCode, DEAL_YM
        );
    }

    private Map<String, Object> transaction(String aptSeq) {
        return jdbcTemplate.queryForMap("SELECT * FROM apartment_transaction WHERE apt_seq = ?", aptSeq);
    }

    private long priceOf(String dedupKey) {
        return jdbcTemplate.queryForObject(
                "SELECT price FROM apartment_transaction WHERE dedup_key = ?", Long.class, dedupKey
        );
    }

    private int transactionCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq LIKE 'T160J-%'", Integer.class
        );
    }

    private List<Map<String, Object>> transactionRows() {
        return jdbcTemplate.queryForList(
                "SELECT * FROM apartment_transaction WHERE apt_seq LIKE 'T160J-%' ORDER BY dedup_key"
        );
    }

    private int pendingGapCount() {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                """, Integer.class);
    }

    private Timestamp lastSeen() {
        return jdbcTemplate.queryForObject("""
                SELECT MIN(last_seen_at) FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                """, Timestamp.class);
    }

    private int apartmentCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment", Integer.class);
    }
}
