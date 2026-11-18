package com.ssafy.ssabangpalbang.batch.integration;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptDetailInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.Coordinate;
import com.ssafy.ssabangpalbang.batch.BatchRunProperties;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;
import com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.District;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService;
import com.ssafy.ssabangpalbang.batch.run.IngestJobNames;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunnerTestAccess;
import com.ssafy.ssabangpalbang.batch.run.IngestScheduler;
import com.ssafy.ssabangpalbang.batch.run.InterruptedExecutionRecovery;
import com.ssafy.ssabangpalbang.batch.run.PipelineResult;
import com.ssafy.ssabangpalbang.batch.run.PipelineTrigger;
import com.ssafy.ssabangpalbang.batch.run.RunResult;
import com.ssafy.ssabangpalbang.batch.run.RunStatus;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncJobConfig;
import com.ssafy.ssabangpalbang.batch.web.BatchInternalController;
import com.ssafy.ssabangpalbang.batch.web.dto.BatchPipelineRequest;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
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
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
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
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.AUG;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.SEP;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.District.GANGNAM;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.District.SEOCHO;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.canceled;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.matchedTrade;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.matchedTrades;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.trades237;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.unmatchedTrade;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.withAptSeq;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.withNameAndRoad;
import static com.ssafy.ssabangpalbang.batch.integration.IngestFixtures.withPrice;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * S15P31F104-164 배치 적재 파이프라인(아파트 → 실거래 → 결손 재처리) 정합성·장애·재시작·동시 실행 통합 검증.
 * 실제 PostgreSQL(Flyway 전체)에서 돌리고, 시나리오마다 끝에서 운영 점검 SQL({@link IngestConsistencyChecker},
 * 불변식 1~8)을 실행해 위반 0행을 확인한다. 아파트 Job이 도는 시나리오는 불변식 9({@code apartment.id}가 줄지 않음)도 본다.
 *
 * <p>외부 API 클라이언트는 모두 mock이다(실제 공공데이터·카카오 API를 호출하지 않는다). 실거래·단지목록 응답은
 * {@link IngestFixtures}가 XML·JSON 픽스처를 실제 클라이언트로 해석한 결과다. 서비스 키는 쓰지 않는다.
 *
 * <p>스펙 I/O 매트릭스(docs/review/spec-batch-ingest-verification.md) 1~12행과 테스트 메서드:
 * <ol>
 *   <li>정상 최초 적재 → {@link #m01_정상_최초_적재는_두_Job이_COMPLETED이고_불변식_위반이_없다}</li>
 *   <li>237/231/6 → {@link #m02_한_Partition_237건_중_6건_미매칭이면_원장_237_231_6이다}</li>
 *   <li>반복 수집 → {@link #m03_같은_입력을_새_runKey로_다시_수집해도_행과_결손이_그대로다}</li>
 *   <li>재조회·정정·해제 → {@link #m04_두_번째_수집의_가격_정정_1건과_해제_1건만_갱신된다}</li>
 *   <li>빈 월·다중 페이지 → {@link #m05_빈_월은_DONE_0건이고_1350건은_2페이지로_DONE이다}</li>
 *   <li>복수 후보·필수값 오류 → {@link #m06_복수_후보와_필수값_오류는_각_사유의_결손이고_RAW_키_규칙을_지킨다}</li>
 *   <li>API 타임아웃 → {@link #m07_API_타임아웃이_재시도_끝에_실패하면_그_Partition만_FAILED이고_결손이_없다}</li>
 *   <li>DB 장애 → {@link #m08_Writer_DB_오류면_그_Chunk가_롤백되고_결손과_카운터가_남지_않는다}</li>
 *   <li>첫 Chunk 후 중단·재시작 → {@link #m09_두번째_Chunk에서_실패한_1350건을_재시작하면_중복_없이_1350행이다}</li>
 *   <li>서버 재시작 → {@link #m10_강제_종료로_남은_실행을_기동_시_정리하고_재시작한다}</li>
 *   <li>동시 요청 → {@link #m11_파이프라인_실행_중_수동_요청은_409이고_스케줄은_건너뛰어_JobExecution이_1개다}</li>
 *   <li>결손 복구 → {@link #m12_수동_규칙을_추가한_뒤_파이프라인을_돌리면_수집_결손과_범위_밖_결손이_모두_RESOLVED다}</li>
 * </ol>
 * 매트릭스 13행(실측 리허설)은 이 테스트 범위가 아니다(docs/review/BATCH_INGEST_VERIFICATION.md).
 *
 * <p>{@code fix164*}·{@code d2_*}는 164 검토에서 찾은 결함·해석 차이(docs/review/BATCH_INGEST_VERIFICATION.md 4절 164-A~D)를
 * 고친 뒤의 정상 테스트다(2026-10-21 사용자 결정 D1·D2, 결함 수정 164-A·164-D). 164-C(Step writeCount)는 m02가 확인한다.
 * {@code u1_*}는 2026-10-22 사용자 결정 U1(저장 거래 + 같은 키 PARSE_ERROR는 행·결손 유지, 점검 I5 예외)을 확인한다.
 * Flyway는 V40(수동 매칭 규칙 소프트 삭제)까지 적용된다.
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
class IngestPipelineIntegrationPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(60);
    private static final long WAIT_SECONDS = 30;
    private static final String TRANSACTION_JOB = IngestJobNames.TRANSACTION_SYNC;
    private static final String APARTMENT_JOB = IngestJobNames.APARTMENT_SYNC;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        IngestFixtures.registerPostgres(registry, POSTGRES);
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
    private BatchInternalController batchInternalController;

    @Autowired
    private ApartmentMatchRuleDeletionService ruleDeletionService;

    @Autowired
    private ConfigurableApplicationContext applicationContext;

    @Autowired
    private Clock clock;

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
    private IngestConsistencyChecker checker;

    @BeforeEach
    void setUp() {
        IngestJobRunnerTestAccess.setPipelinePollInterval(jobRunner, Duration.ofMillis(50));
        checker = new IngestConsistencyChecker(jdbcTemplate);
        doReturn(List.of()).when(listClient).findBySigunguCode(anyString());
        doAnswer(invocation -> IngestFixtures.basisInfo(invocation.getArgument(0)))
                .when(basisInfoClient).getBasic(anyString());
        doReturn(Optional.of(new AptDetailInfo("100", "200"))).when(basisInfoClient).getDetail(anyString());
        doReturn(Optional.of(new Coordinate(127.03, 37.50))).when(geocodingClient).find(anyString());
        defaultEmptyTrades();
    }

    @AfterEach
    void cleanup() throws Exception {
        release.countDown();
        awaitPipelineIdle();
        for (String jobName : IngestJobNames.ALL) {
            for (JobExecution running : jobExplorer.findRunningJobExecutions(jobName)) {
                try {
                    awaitFinished(running.getId());
                } catch (AssertionError ignored) {
                    // 강제 종료 재현으로 남은 실행 중 메타는 아래 메타 삭제로 지운다.
                }
            }
        }
        IngestFixtures.cleanup(jdbcTemplate);
        IngestFixtures.deleteBatchMetadata(jdbcTemplate, IngestJobNames.ALL);
    }

    // =====================================================================
    // 매트릭스 1~12행
    // =====================================================================

    @Test
    void m01_정상_최초_적재는_두_Job이_COMPLETED이고_불변식_위반이_없다() throws Exception {
        // 불변식 9를 실제로 확인하도록 기존 단지 3개(강남 1~3)를 먼저 둔다. 아파트 Job은 이 행을 UPDATE 경로로 갱신해야 하고
        // id를 바꾸지 않아야 한다. 1번은 옛 이름이라 이름도 바뀐다.
        List<Long> existingIds = IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 3);
        jdbcTemplate.update("UPDATE apartment SET name = '옛이름단지' WHERE id = ?", existingIds.get(0));
        givenApartmentList(GANGNAM, 5);
        givenApartmentList(SEOCHO, 3);
        givenTrades(GANGNAM, AUG, concat(matchedTrades(GANGNAM, 5, 5, AUG), List.of(unmatchedTrade(GANGNAM, 1, AUG))));
        givenTrades(GANGNAM, SEP, matchedTrades(GANGNAM, 5, 10, SEP));
        givenTrades(SEOCHO, AUG, matchedTrades(SEOCHO, 3, 3, AUG));
        givenTrades(SEOCHO, SEP, concat(matchedTrades(SEOCHO, 3, 3, SEP), List.of(unmatchedTrade(SEOCHO, 1, SEP))));
        Set<Long> apartmentsBefore = checker.apartmentIds();
        assertThat(apartmentsBefore).containsAll(existingIds);

        PipelineRun run = runPipeline(AUG, SEP);

        assertThat(run.apartment().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(run.transaction().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(run.transaction().getJobParameters().getString("runKey")).isEqualTo(run.runKey());
        assertThat(apartmentTask(run.runKey(), GANGNAM)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 5).containsEntry("inserted_count", 2)
                .containsEntry("updated_count", 3).containsEntry("gap_count", 0);
        for (int number = 1; number <= 3; number++) {
            assertThat(jdbcTemplate.queryForMap(
                    "SELECT id, name, household_count FROM apartment WHERE complex_code = ?", GANGNAM.complexCode(number)
            )).as("기존 단지 %d는 같은 id로 UPDATE된다", number)
                    .containsEntry("id", existingIds.get(number - 1))
                    .containsEntry("name", GANGNAM.apartmentName(number))
                    .containsEntry("household_count", 100);
        }
        assertThat(apartmentTask(run.runKey(), SEOCHO)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 3).containsEntry("inserted_count", 3);
        assertThat(task(run.runKey(), GANGNAM, AUG)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 6).containsEntry("matched_count", 5)
                .containsEntry("gap_count", 1).containsEntry("inserted_count", 5).containsEntry("page_count", 1);
        assertThat(task(run.runKey(), GANGNAM, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 10).containsEntry("inserted_count", 10);
        assertThat(task(run.runKey(), SEOCHO, AUG)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 3).containsEntry("inserted_count", 3);
        assertThat(task(run.runKey(), SEOCHO, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 4).containsEntry("matched_count", 3).containsEntry("gap_count", 1);
        assertThat(fixtureApartmentCount()).isEqualTo(8);
        assertThat(fixtureTransactionCount()).isEqualTo(21);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM apartment_transaction
                WHERE apt_seq LIKE 'T164%' AND match_method = 'ROAD_ADDRESS' AND matcher_version = 'match-v2'
                """, Integer.class)).isEqualTo(21);
        assertThat(pendingTransactionGapCount()).isEqualTo(2);
        checker.assertNoViolations("정상 최초 적재");
        checker.assertApartmentIdsNotReduced("정상 최초 적재", apartmentsBefore);
    }

    @Test
    void m02_한_Partition_237건_중_6건_미매칭이면_원장_237_231_6이다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 231);
        givenTrades(GANGNAM, SEP, trades237(GANGNAM, SEP));
        String runKey = nextRunKey();

        JobExecution execution = runTransactionJob(runKey, SEP, SEP);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        Map<String, Object> task = task(runKey, GANGNAM, SEP);
        assertThat(task).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 237)
                .containsEntry("matched_count", 231)
                .containsEntry("gap_count", 6)
                .containsEntry("inserted_count", 231)
                .containsEntry("updated_count", 0)
                .containsEntry("page_count", 1);
        assertThat(fixtureTransactionCount()).isEqualTo(231);
        assertThat(pendingTransactionGapCount()).isEqualTo(6);
        assertThat(jdbcTemplate.queryForList("""
                SELECT DISTINCT reason_code FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                """, String.class)).containsExactly("APARTMENT_NOT_FOUND");
        StepExecution worker = workerStep(execution.getId(), GANGNAM, SEP);
        assertThat(worker.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        // 인수 조건(2026-10-21 사용자 결정 D1): readCount = writeCount = 원장 fetched(237), 원장 inserted+updated = 231.
        // Processor가 결손도 Writer로 넘기므로(거르지 않음) writeCount는 matched + gap이다.
        assertThat(worker.getReadCount()).as("Batch readCount = 원장 fetched").isEqualTo(237L);
        assertThat(worker.getWriteCount()).as("Batch writeCount = 원장 fetched").isEqualTo(237L);
        assertThat(worker.getFilterCount()).isZero();
        assertThat(((Integer) task.get("inserted_count")) + ((Integer) task.get("updated_count"))).isEqualTo(231);
        checker.assertNoViolations("237/231/6");
    }

    @Test
    void m03_같은_입력을_새_runKey로_다시_수집해도_행과_결손이_그대로다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 231);
        givenTrades(GANGNAM, SEP, trades237(GANGNAM, SEP));
        runTransactionJob(nextRunKey(), SEP, SEP);
        List<Map<String, Object>> transactionsBefore = transactionRows();
        List<Map<String, Object>> gapsBefore = gapIdentityRows();
        String secondRunKey = nextRunKey();

        JobExecution second = runTransactionJob(secondRunKey, SEP, SEP);

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(secondRunKey, GANGNAM, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 237)
                .containsEntry("matched_count", 231)
                .containsEntry("gap_count", 6)
                .containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 0);
        assertThat(transactionRows()).isEqualTo(transactionsBefore);
        assertThat(gapIdentityRows()).isEqualTo(gapsBefore);
        checker.assertNoViolations("반복 수집");
    }

    @Test
    void m04_두_번째_수집의_가격_정정_1건과_해제_1건만_갱신된다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 231);
        List<AptTradeItem> trades = new ArrayList<>(trades237(GANGNAM, SEP));
        givenTrades(GANGNAM, SEP, trades);
        runTransactionJob(nextRunKey(), SEP, SEP);
        Map<String, Map<String, Object>> before = transactionRowsByKey();
        // 앞 6건은 미매칭이라 6·7번째가 첫 매칭 거래(단지 1·2)다.
        AptTradeItem corrected = withPrice(trades.get(6), "105,000");
        AptTradeItem cancelled = canceled(trades.get(7), "26.09.20");
        trades.set(6, corrected);
        trades.set(7, cancelled);
        givenTrades(GANGNAM, SEP, trades);
        String secondRunKey = nextRunKey();

        JobExecution second = runTransactionJob(secondRunKey, SEP, SEP);

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(secondRunKey, GANGNAM, SEP)).containsEntry("updated_count", 2)
                .containsEntry("inserted_count", 0)
                .containsEntry("matched_count", 231)
                .containsEntry("gap_count", 6);
        Map<String, Map<String, Object>> after = transactionRowsByKey();
        assertThat(after.keySet()).isEqualTo(before.keySet());
        Set<String> changed = new HashSet<>();
        for (String key : before.keySet()) {
            if (!before.get(key).equals(after.get(key))) {
                changed.add(key);
            }
        }
        assertThat(changed).containsExactlyInAnyOrder(dedupKey(corrected), dedupKey(cancelled));
        assertThat(after.get(dedupKey(corrected))).containsEntry("price", 105_000L)
                .containsEntry("is_canceled", false);
        assertThat(after.get(dedupKey(cancelled))).containsEntry("is_canceled", true)
                .containsEntry("canceled_date", Date.valueOf(LocalDate.of(2026, 9, 20)));
        checker.assertNoViolations("재조회·정정·해제");
    }

    @Test
    void m05_빈_월은_DONE_0건이고_1350건은_2페이지로_DONE이다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 231);
        // 1,350건 XML 픽스처는 실제 AptTradeClient가 2페이지(1,000 + 350)로 읽는다. 서초구는 totalCount=0 응답이다.
        givenTrades(GANGNAM, SEP, matchedTrades(GANGNAM, 231, 1350, SEP));
        String runKey = nextRunKey();

        JobExecution execution = runTransactionJob(runKey, SEP, SEP);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 1350)
                .containsEntry("matched_count", 1350)
                .containsEntry("inserted_count", 1350)
                .containsEntry("page_count", 2);
        assertThat(task(runKey, SEOCHO, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 0)
                .containsEntry("matched_count", 0)
                .containsEntry("gap_count", 0)
                .containsEntry("page_count", 1);
        assertThat(fixtureTransactionCount()).isEqualTo(1350);
        checker.assertNoViolations("빈 월·다중 페이지");
    }

    @Test
    void m06_복수_후보와_필수값_오류는_각_사유의_결손이고_RAW_키_규칙을_지킨다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 3);
        // 같은 도로명 주소의 단지 2개(이름도 거래와 다르다) → 도로명 단계 후보 2개, 이름으로 확정 불가
        for (String suffix : List.of("가", "나")) {
            jdbcTemplate.update("""
                    INSERT INTO apartment (
                        complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                        longitude, latitude
                    ) VALUES (?, ?, '서울특별시 강남구 백육십사중복로 1', '11680', '강남구', '역삼동', '1168010100', 127.03, 37.50)
                    """, "T164-AMB-" + suffix, "백육십사중복" + suffix);
        }
        AptTradeItem ambiguous = withAptSeq(
                withNameAndRoad(matchedTrade(GANGNAM, 1, SEP, 3), "백육십사중복", "백육십사중복로", "00001"),
                "T164G-AMB"
        );
        AptTradeItem invalid = withAptSeq(matchedTrade(GANGNAM, 2, SEP, 3), null);
        givenTrades(GANGNAM, SEP, concat(matchedTrades(GANGNAM, 3, 3, SEP), List.of(ambiguous, invalid)));
        String runKey = nextRunKey();

        JobExecution execution = runTransactionJob(runKey, SEP, SEP);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("fetched_count", 5)
                .containsEntry("matched_count", 3)
                .containsEntry("gap_count", 2);
        Map<String, Object> ambiguousGap = pendingGap("AMBIGUOUS_MATCH");
        assertThat(ambiguousGap).containsEntry("gap_key", dedupKey(ambiguous))
                .containsEntry("matcher_version", "match-v2");
        Map<String, Object> invalidGap = pendingGap("INVALID_FIELD");
        String rawKey = (String) invalidGap.get("gap_key");
        assertThat(rawKey).startsWith(RawGapKey.PREFIX).hasSize(68)
                .isEqualTo(RawGapKey.of(TradeNormalizer.payload(invalid)));
        assertThat(invalidGap.get("matcher_version")).as("필드 오류 결손은 매처를 거치지 않는다").isNull();
        assertThat(fixtureTransactionCount()).isEqualTo(3);
        checker.assertNoViolations("복수 후보·필수값 오류");
    }

    @Test
    void m07_API_타임아웃이_재시도_끝에_실패하면_그_Partition만_FAILED이고_결손이_없다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 3);
        IngestFixtures.seedApartments(jdbcTemplate, SEOCHO, 3);
        doThrow(ExternalApiException.from(
                ExternalApiException.ErrorCode.EXTERNAL_API_FAILED, "실거래 API",
                new ResourceAccessException("Read timed out")
        )).when(tradeClient).fetch(GANGNAM.lawdCode, SEP);
        givenTrades(SEOCHO, SEP, concat(matchedTrades(SEOCHO, 3, 3, SEP), List.of(unmatchedTrade(SEOCHO, 1, SEP))));
        String runKey = nextRunKey();

        JobExecution execution = runTransactionJob(runKey, SEP, SEP);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(tradeClient, times(3)).fetch(GANGNAM.lawdCode, SEP);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "EXTERNAL_API_FAILED")
                .containsEntry("fetched_count", 0)
                .containsEntry("gap_count", 0);
        assertThat(task(runKey, SEOCHO, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 4)
                .containsEntry("gap_count", 1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE gap_key LIKE 'T164G%'", Integer.class
        )).as("실패 Partition은 결손을 남기지 않는다").isZero();
        assertThat(workerStep(execution.getId(), GANGNAM, SEP).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(workerStep(execution.getId(), SEOCHO, SEP).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(stepNames(execution.getId()))
                .as("Partition이 실패하면 결손 재처리 Step은 실행하지 않는다")
                .doesNotContain(TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        checker.assertNoViolations("API 타임아웃");
    }

    @Test
    void m08_Writer_DB_오류면_그_Chunk가_롤백되고_결손과_카운터가_남지_않는다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 10);
        List<AptTradeItem> matched = matchedTrades(GANGNAM, 10, 10, SEP);
        givenTrades(GANGNAM, SEP, concat(matched, IngestFixtures.unmatchedTrades(GANGNAM, 2, SEP)));
        // 이전 실행의 결손: 이번 Chunk가 저장하면 같은 트랜잭션에서 RESOLVED로 닫힐 키다(해결 단계의 롤백 확인용).
        String earlierGapKey = dedupKey(matched.get(0));
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, '{}'::jsonb, 'APARTMENT_NOT_FOUND')
                """, earlierGapKey);
        String runKey = nextRunKey();
        // DB 장애 주입: Writer 마지막 단계(원장 카운터 누적)만 실패시킨다. 그 앞의 실거래 UPSERT·결손 해결·결손 기록은 이미
        // 실행된 뒤라, 같은 Chunk 트랜잭션으로 모두 롤백돼야 아래 검증을 통과한다. 원장 시작·종료(카운터 0)는 통과한다.
        jdbcTemplate.execute("""
                ALTER TABLE transaction_ingest_task
                    ADD CONSTRAINT ck_test_164_counter_fail CHECK (fetched_count = 0) NOT VALID
                """);
        JobExecution execution;
        try {
            execution = runTransactionJob(runKey, SEP, SEP);
        } finally {
            jdbcTemplate.execute("ALTER TABLE transaction_ingest_task DROP CONSTRAINT ck_test_164_counter_fail");
        }

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "DB_ERROR")
                .containsEntry("fetched_count", 0)
                .containsEntry("matched_count", 0)
                .containsEntry("inserted_count", 0)
                .containsEntry("gap_count", 0);
        assertThat(fixtureTransactionCount()).as("실거래 UPSERT 롤백").isZero();
        assertThat(gapByKey(earlierGapKey)).as("결손 해결 롤백").containsEntry("status", "PENDING")
                .containsEntry("resolved_by", null);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class))
                .as("결손 기록 롤백(이전 결손 1행만 남는다)").isEqualTo(1);
        assertThat(workerStep(execution.getId(), GANGNAM, SEP).getStatus()).isEqualTo(BatchStatus.FAILED);
        checker.assertNoViolations("DB 장애");
    }

    @Test
    void m09_두번째_Chunk에서_실패한_1350건을_재시작하면_중복_없이_1350행이다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 231);
        givenTrades(GANGNAM, SEP, matchedTrades(GANGNAM, 231, 1350, SEP));
        String runKey = nextRunKey();
        // 1,350번째 거래(단지 195, 6층)만 막는다. chunk-size 1000이라 두 번째 Chunk 쓰기가 실패한다.
        jdbcTemplate.execute("""
                ALTER TABLE apartment_transaction
                    ADD CONSTRAINT ck_test_164_chunk_fail CHECK (NOT (apt_seq = 'T164G-195' AND floor = 6)) NOT VALID
                """);
        JobExecution first;
        try {
            first = runTransactionJob(runKey, SEP, SEP);
        } finally {
            jdbcTemplate.execute("ALTER TABLE apartment_transaction DROP CONSTRAINT ck_test_164_chunk_fail");
        }

        assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(fixtureTransactionCount()).as("첫 Chunk는 커밋됐다").isEqualTo(1000);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "DB_ERROR")
                .containsEntry("fetched_count", 1000)
                .containsEntry("inserted_count", 1000);
        checker.assertNoViolations("첫 Chunk 후 실패");

        RunResult result = jobRunner.restart(TRANSACTION_JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        assertThat(awaitFinished(result.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(fixtureTransactionCount()).isEqualTo(1350);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT dedup_key) FROM apartment_transaction WHERE apt_seq LIKE 'T164%'", Integer.class
        )).isEqualTo(1350);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 1350)
                .containsEntry("matched_count", 1350)
                .containsEntry("inserted_count", 350)
                .containsEntry("updated_count", 0)
                .containsEntry("retry_count", 1)
                .containsEntry("job_execution_id", result.jobExecutionId());
        checker.assertNoViolations("재시작 후");
    }

    @Test
    void m10_강제_종료로_남은_실행을_기동_시_정리하고_재시작한다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 5);
        doThrow(ExternalApiException.resultCode(
                ExternalApiException.ErrorCode.EXTERNAL_API_FAILED, "실거래 API", "22"
        )).when(tradeClient).fetch(anyString(), anyString());
        String runKey = nextRunKey();
        JobExecution failed = runTransactionJob(runKey, SEP, SEP);
        assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
        simulateKilledDuringExecution(failed.getId(), runKey);
        assertThat(runningTaskCount(runKey)).isEqualTo(2);
        // 메타가 실행 중으로 남아 있어 SQL만으로는 고립을 알 수 없다(불변식 4 위반 아님). 기동 시 정리가 필요한 이유다.
        assertThat(checker.violationsOf("I4")).isEmpty();
        assertThat(jobRunner.restart(TRANSACTION_JOB, runKey).status()).isEqualTo(RunStatus.ALREADY_RUNNING);

        publishApplicationReady();

        assertThat(jdbcTemplate.queryForList(
                "SELECT status, last_error_code FROM transaction_ingest_task WHERE run_key = ?", runKey
        )).hasSize(2).allSatisfy(task -> assertThat(task)
                .containsEntry("status", "FAILED")
                .containsEntry("last_error_code", InterruptedExecutionRecovery.INTERRUPTED_ERROR_CODE));
        assertThat(jobExplorer.getJobExecution(failed.getId()).getStatus()).isEqualTo(BatchStatus.FAILED);
        checker.assertNoViolations("기동 시 정리 후");

        defaultEmptyTrades();
        givenTrades(GANGNAM, SEP, matchedTrades(GANGNAM, 5, 5, SEP));
        RunResult result = jobRunner.restart(TRANSACTION_JOB, runKey);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        assertThat(awaitFinished(result.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForList(
                "SELECT status, retry_count, last_error_code FROM transaction_ingest_task WHERE run_key = ?", runKey
        )).hasSize(2).allSatisfy(task -> assertThat(task)
                .containsEntry("status", "DONE")
                .containsEntry("retry_count", 1)
                .containsEntry("last_error_code", null));
        assertThat(fixtureTransactionCount()).isEqualTo(5);
        checker.assertNoViolations("서버 재시작 후 재시작");
    }

    @Test
    void m11_파이프라인_실행_중_수동_요청은_409이고_스케줄은_건너뛰어_JobExecution이_1개다() throws Exception {
        CountDownLatch entered = blockApartmentList();
        PipelineResult first = jobRunner.startPipeline(SEP, SEP, PipelineTrigger.MANUAL);
        assertThat(first.status()).isEqualTo(RunStatus.STARTED);
        assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        // 실행 중: RUNNING 원장은 실행 중 JobExecution이 있으므로 위반이 아니다.
        checker.assertNoViolations("파이프라인 실행 중");

        assertThatThrownBy(() -> batchInternalController.startPipeline(new BatchPipelineRequest(SEP, SEP)))
                .isInstanceOfSatisfying(BusinessException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.BATCH_JOB_ALREADY_RUNNING);
                    assertThat(exception.getErrorCode().getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
        IngestScheduler scheduler = new IngestScheduler(jobRunner, new BatchRunProperties(
                new BatchRunProperties.Schedule(true, BatchRunProperties.Schedule.DEFAULT_CRON, 3), ""
        ), clock);
        scheduler.runScheduledPipeline();
        assertThat(executionCount(APARTMENT_JOB)).isEqualTo(1);
        assertThat(executionCount(TRANSACTION_JOB)).isZero();

        release.countDown();
        awaitPipelineIdle();

        assertThat(executionCount(APARTMENT_JOB)).isEqualTo(1);
        assertThat(executionCount(TRANSACTION_JOB)).isEqualTo(1);
        assertThat(executionIds(TRANSACTION_JOB, first.runKey())).hasSize(1);
        assertThat(jobExplorer.getJobExecution(executionIds(TRANSACTION_JOB, first.runKey()).get(0)).getStatus())
                .isEqualTo(BatchStatus.COMPLETED);
        checker.assertNoViolations("동시 요청 후");
    }

    @Test
    void m12_수동_규칙을_추가한_뒤_파이프라인을_돌리면_수집_결손과_범위_밖_결손이_모두_RESOLVED다() throws Exception {
        List<Long> apartmentIds = IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 5);
        AptTradeItem augOrphan = unmatchedTrade(GANGNAM, 1, AUG);
        AptTradeItem sepOrphan = unmatchedTrade(GANGNAM, 2, SEP);
        givenTrades(GANGNAM, AUG, concat(matchedTrades(GANGNAM, 5, 5, AUG), List.of(augOrphan)));
        givenTrades(GANGNAM, SEP, concat(matchedTrades(GANGNAM, 5, 5, SEP), List.of(sepOrphan)));
        Set<Long> apartmentsBefore = checker.apartmentIds();
        PipelineRun first = runPipeline(AUG, SEP);
        assertThat(first.transaction().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(pendingTransactionGapCount()).isEqualTo(2);
        checker.assertNoViolations("결손 복구 전");

        // 관리자 수동 매칭(207) 대신 규칙을 SQL로 커밋한다.
        jdbcTemplate.update("INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, '', ?)",
                augOrphan.aptSeq(), apartmentIds.get(0));
        jdbcTemplate.update("INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, '', ?)",
                sepOrphan.aptSeq(), apartmentIds.get(1));
        // 두 번째 실행은 9월만 수집한다. 8월 결손은 수집 범위 밖이라 마지막 결손 재처리 Step이 닫는다.
        PipelineRun second = runPipeline(SEP, SEP);

        assertThat(second.transaction().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(gapByKey(dedupKey(sepOrphan))).as("수집 Writer가 닫은 결손")
                .containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        assertThat(gapByKey(dedupKey(augOrphan))).as("결손 재처리 Step이 닫은 결손")
                .containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        assertThat(transactionByKey(dedupKey(sepOrphan))).containsEntry("apartment_id", apartmentIds.get(1))
                .containsEntry("match_method", "MANUAL_RULE");
        assertThat(transactionByKey(dedupKey(augOrphan))).containsEntry("apartment_id", apartmentIds.get(0))
                .containsEntry("match_method", "MANUAL_RULE");
        assertThat(task(second.runKey(), GANGNAM, SEP)).containsEntry("matched_count", 6)
                .containsEntry("gap_count", 0)
                .containsEntry("inserted_count", 1);
        StepExecution reprocess = step(second.transaction().getId(), TransactionSyncJobConfig.GAP_REPROCESS_STEP_NAME);
        assertThat(reprocess.getWriteCount()).as("재처리로 해결한 결손 수").isEqualTo(1L);
        assertThat(pendingTransactionGapCount()).isZero();
        checker.assertNoViolations("결손 복구 후");
        checker.assertApartmentIdsNotReduced("결손 복구", apartmentsBefore);
    }

    // =====================================================================
    // 164 발견 사항 수정 확인(2026-10-21 사용자 결정 D1·D2, 결함 수정 164-A·164-D). 164-C는 m02로 옮겼다.
    // =====================================================================

    @Test
    void fix164A_정상_거래와_같은_키의_PARSE_ERROR_거래는_쌍둥이로_흡수돼_불변식_5를_지킨다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 1);
        AptTradeItem valid = matchedTrade(GANGNAM, 1, SEP, 3);
        AptTradeItem unparsable = withPrice(valid, "가격오류");
        // 결손 대상이 먼저 와도(응답 순서와 무관하게) 같은 결과다.
        givenTrades(GANGNAM, SEP, List.of(unparsable, valid));
        String runKey = nextRunKey();

        JobExecution execution = runTransactionJob(runKey, SEP, SEP);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(runKey, GANGNAM, SEP)).containsEntry("fetched_count", 2)
                .containsEntry("matched_count", 2)
                .containsEntry("gap_count", 0)
                .containsEntry("inserted_count", 1);
        assertThat(fixtureTransactionCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class))
                .as("거짓 RESOLVED 이력도 남지 않는다").isZero();
        checker.assertNoViolations("PARSE_ERROR 쌍둥이");
    }

    @Test
    void u1_저장된_거래가_같은_키로_PARSE_ERROR만_오면_행과_결손을_모두_유지하고_정상_값이_오면_RESOLVED된다()
            throws Exception {
        // 2026-10-22 사용자 결정 U1: 행은 지우지 않고(D2 떼어내기는 매칭 실패만) PENDING 결손은 응답 깨짐 신호로 남긴다.
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 1);
        AptTradeItem valid = matchedTrade(GANGNAM, 1, SEP, 3);
        String key = dedupKey(valid);
        givenTrades(GANGNAM, SEP, List.of(valid));
        runTransactionJob(nextRunKey(), SEP, SEP);
        Map<String, Object> saved = transactionByKey(key);

        givenTrades(GANGNAM, SEP, List.of(withPrice(valid, "가격오류")));
        String brokenRunKey = nextRunKey();
        JobExecution broken = runTransactionJob(brokenRunKey, SEP, SEP);

        assertThat(broken.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactionByKey(key)).as("저장 행은 유지한다").isEqualTo(saved);
        assertThat(pendingGap("PARSE_ERROR")).containsEntry("gap_key", key);
        assertThat(task(brokenRunKey, GANGNAM, SEP)).containsEntry("matched_count", 0)
                .containsEntry("gap_count", 1);
        checker.assertNoViolations("저장 거래 + 같은 키 PARSE_ERROR(I5 예외)");

        givenTrades(GANGNAM, SEP, List.of(valid));
        JobExecution recovered = runTransactionJob(nextRunKey(), SEP, SEP);

        assertThat(recovered.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(gapByKey(key)).as("정상 값이 다시 오면 UPSERT와 같은 Chunk에서 닫힌다")
                .containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        assertThat(pendingTransactionGapCount()).isZero();
        assertThat(fixtureTransactionCount()).isEqualTo(1);
        checker.assertNoViolations("정상 값 재수집 후");
    }

    @Test
    void fix164B_SQL로_지운_규칙으로_저장된_거래가_다음_수집에서_매칭에_실패하면_떼어내_결손으로_남긴다() throws Exception {
        List<Long> apartmentIds = IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 1);
        AptTradeItem orphan = unmatchedTrade(GANGNAM, 1, SEP);
        jdbcTemplate.update("INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, '', ?)",
                orphan.aptSeq(), apartmentIds.get(0));
        givenTrades(GANGNAM, SEP, List.of(orphan));
        runTransactionJob(nextRunKey(), SEP, SEP);
        assertThat(transactionByKey(dedupKey(orphan))).containsEntry("match_method", "MANUAL_RULE");
        // 관리자 서비스를 거치지 않고 SQL로 규칙 행을 지운 경우(D2, BATCH_INGEST 10.5 재수집 떼어내기)
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        String secondRunKey = nextRunKey();

        JobExecution second = runTransactionJob(secondRunKey, SEP, SEP);

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(fixtureTransactionCount()).as("단지에서 떼어낸 거래는 행을 지운다").isZero();
        assertThat(pendingGap("APARTMENT_NOT_FOUND")).containsEntry("gap_key", dedupKey(orphan));
        assertThat(task(secondRunKey, GANGNAM, SEP)).containsEntry("matched_count", 0)
                .containsEntry("gap_count", 1);
        checker.assertNoViolations("매칭 실패한 저장 거래");
    }

    @Test
    void d2_관리자가_규칙을_지우면_거래가_결손이_되고_그_아파트로의_자동_매칭은_막히며_규칙을_다시_만들면_다시_붙는다()
            throws Exception {
        List<Long> apartmentIds = IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 2);
        long first = apartmentIds.get(0);
        long second = apartmentIds.get(1);
        // blocked: 도로명으로 단지 1에 붙는 거래, 규칙도 단지 1. moved: 도로명으로 단지 2에 붙는 거래, 규칙은 잘못된 단지 1.
        AptTradeItem blocked = matchedTrade(GANGNAM, 1, SEP, 3);
        AptTradeItem moved = matchedTrade(GANGNAM, 2, SEP, 3);
        long blockedRule = insertRule(blocked.aptSeq(), first);
        long wrongRule = insertRule(moved.aptSeq(), first);
        givenTrades(GANGNAM, SEP, List.of(blocked, moved));
        runTransactionJob(nextRunKey(), SEP, SEP);
        assertThat(transactionByKey(dedupKey(blocked))).containsEntry("apartment_id", first)
                .containsEntry("match_method", "MANUAL_RULE");
        assertThat(transactionByKey(dedupKey(moved))).containsEntry("apartment_id", first)
                .containsEntry("match_method", "MANUAL_RULE");

        // 207 관리자 화면이 호출할 서비스(소프트 삭제 + 거래 떼어내기, 한 트랜잭션)
        assertThat(ruleDeletionService.delete(blockedRule, "ADMIN:7").detachedTransactions()).isEqualTo(1);
        assertThat(ruleDeletionService.delete(wrongRule, "ADMIN:7").detachedTransactions()).isEqualTo(1);
        assertThat(fixtureTransactionCount()).isZero();
        assertThat(pendingTransactionGapCount()).isEqualTo(2);
        checker.assertNoViolations("규칙 삭제 직후");

        String recollect = nextRunKey();
        runTransactionJob(recollect, SEP, SEP);

        assertThat(transactionByKey(dedupKey(moved))).as("다른 아파트로의 자동 매칭은 막지 않는다")
                .containsEntry("apartment_id", second).containsEntry("match_method", "ROAD_ADDRESS");
        assertThat(gapByKey(dedupKey(moved))).containsEntry("status", "RESOLVED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE dedup_key = ?", Integer.class, dedupKey(blocked)
        )).as("지운 규칙의 아파트로는 자동 매칭하지 않는다").isZero();
        assertThat(pendingGap("APARTMENT_NOT_FOUND")).containsEntry("gap_key", dedupKey(blocked));
        assertThat(task(recollect, GANGNAM, SEP)).containsEntry("matched_count", 1).containsEntry("gap_count", 1);
        checker.assertNoViolations("규칙 삭제 후 재수집");

        insertRule(blocked.aptSeq(), first);
        runTransactionJob(nextRunKey(), SEP, SEP);

        assertThat(transactionByKey(dedupKey(blocked))).as("관리자가 같은 규칙을 다시 만들면 다시 붙는다")
                .containsEntry("apartment_id", first).containsEntry("match_method", "MANUAL_RULE");
        assertThat(pendingTransactionGapCount()).isZero();
        checker.assertNoViolations("규칙 재생성 후");
    }

    @Test
    void fix164D_원장_종료_기록이_실패하면_Job이_FAILED이고_제약을_풀면_재시작으로_복구된다() throws Exception {
        IngestFixtures.seedApartments(jdbcTemplate, GANGNAM, 1);
        givenTrades(GANGNAM, SEP, matchedTrades(GANGNAM, 1, 1, SEP));
        String runKey = nextRunKey();
        // 원장 종료(DONE 기록)만 실패시킨다. 시작(RUNNING)·카운터 누적·FAILED 기록은 통과한다.
        jdbcTemplate.execute("""
                ALTER TABLE transaction_ingest_task
                    ADD CONSTRAINT ck_test_164_finish_fail CHECK (status <> 'DONE') NOT VALID
                """);
        JobExecution failed;
        try {
            failed = runTransactionJob(runKey, SEP, SEP);
        } finally {
            jdbcTemplate.execute("ALTER TABLE transaction_ingest_task DROP CONSTRAINT ck_test_164_finish_fail");
        }

        // 164-D: 리스너가 Step을 FAILED로 바꿔 Spring Batch AbstractStep이 그 상태를 저장하고 Job이 FAILED가 된다.
        assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(workerStep(failed.getId(), GANGNAM, SEP).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(jobExplorer.getJobExecution(failed.getId()).getStatus()).as("메타에 저장된 상태")
                .isEqualTo(BatchStatus.FAILED);
        assertThat(jdbcTemplate.queryForList(
                "SELECT status, last_error_code FROM transaction_ingest_task WHERE run_key = ?", runKey
        )).hasSize(2).allSatisfy(task -> assertThat(task)
                .containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "DB_ERROR"));
        assertThat(checker.violationsOf("I3")).isEmpty();
        assertThat(checker.violationsOf("I4")).isEmpty();

        RunResult restart = jobRunner.restart(TRANSACTION_JOB, runKey);

        assertThat(restart.status()).isEqualTo(RunStatus.STARTED);
        assertThat(awaitFinished(restart.jobExecutionId()).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForList(
                "SELECT status, retry_count FROM transaction_ingest_task WHERE run_key = ?", runKey
        )).hasSize(2).allSatisfy(task -> assertThat(task)
                .containsEntry("status", "DONE")
                .containsEntry("retry_count", 1));
        assertThat(fixtureTransactionCount()).isEqualTo(1);
        assertThat(checker.violationsOf("I3")).isEmpty();
        assertThat(checker.violationsOf("I4")).isEmpty();
        checker.assertNoViolations("원장 종료 기록 실패 후 재시작");
    }

    // =====================================================================
    // 도구
    // =====================================================================

    private record PipelineRun(String runKey, JobExecution apartment, JobExecution transaction) {
    }

    private PipelineRun runPipeline(String fromYm, String toYm) throws Exception {
        PipelineResult started = jobRunner.startPipeline(fromYm, toYm, PipelineTrigger.MANUAL);
        assertThat(started.status()).as(started.message()).isEqualTo(RunStatus.STARTED);
        awaitPipelineIdle();
        JobExecution apartment = jobExplorer.getJobExecution(started.jobExecutionId());
        List<Long> transactionIds = executionIds(TRANSACTION_JOB, started.runKey());
        assertThat(transactionIds).as("같은 runKey의 실거래 실행").hasSize(1);
        return new PipelineRun(started.runKey(), apartment, jobExplorer.getJobExecution(transactionIds.get(0)));
    }

    private JobExecution runTransactionJob(String runKey, String fromYm, String toYm) throws Exception {
        return jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", runKey)
                .addString("fromYm", fromYm)
                .addString("toYm", toYm)
                .toJobParameters());
    }

    /** 파이프라인 runKey(오늘 날짜)와 겹치지 않는 날짜의 runKey. */
    private static String nextRunKey() {
        return "20200101_%03d".formatted(RUN_SEQUENCE.incrementAndGet());
    }

    private void defaultEmptyTrades() {
        doAnswer(invocation -> IngestFixtures.tradeResponse(
                invocation.getArgument(0), invocation.getArgument(1), List.of()
        )).when(tradeClient).fetch(anyString(), anyString());
    }

    private void givenTrades(District district, String dealYm, List<AptTradeItem> trades) {
        doReturn(IngestFixtures.tradeResponse(district.lawdCode, dealYm, trades))
                .when(tradeClient).fetch(district.lawdCode, dealYm);
    }

    private void givenApartmentList(District district, int count) {
        doReturn(IngestFixtures.apartmentList(district, count)).when(listClient).findBySigunguCode(district.lawdCode);
    }

    /** 단지목록 조회가 {@link #release}까지 기다린다. 돌려준 래치는 첫 조회가 들어오면 열린다. */
    private CountDownLatch blockApartmentList() {
        CountDownLatch entered = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            if (!release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("테스트 지연 mock이 풀리지 않았습니다.");
            }
            return List.of();
        }).when(listClient).findBySigunguCode(anyString());
        return entered;
    }

    private void awaitPipelineIdle() throws InterruptedException {
        long deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos();
        while (IngestJobRunnerTestAccess.isPipelineActive(jobRunner)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("파이프라인이 제한 시간 안에 끝나지 않았습니다.");
            }
            Thread.sleep(50);
        }
    }

    private JobExecution awaitFinished(long jobExecutionId) throws InterruptedException {
        long deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos();
        while (true) {
            JobExecution execution = jobExplorer.getJobExecution(jobExecutionId);
            if (execution != null && !execution.isRunning()) {
                return execution;
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Job 실행이 제한 시간 안에 끝나지 않았습니다: " + jobExecutionId);
            }
            Thread.sleep(50);
        }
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

    private StepExecution workerStep(long jobExecutionId, District district, String dealYm) {
        return step(jobExecutionId,
                TransactionSyncJobConfig.WORKER_STEP_NAME + ":" + district.lawdCode + "_" + dealYm);
    }

    private StepExecution step(long jobExecutionId, String stepName) {
        return jobExplorer.getJobExecution(jobExecutionId).getStepExecutions().stream()
                .filter(step -> step.getStepName().equals(stepName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Step이 실행되지 않았습니다: " + stepName));
    }

    private List<String> stepNames(long jobExecutionId) {
        return jobExplorer.getJobExecution(jobExecutionId).getStepExecutions().stream()
                .map(StepExecution::getStepName)
                .toList();
    }

    private List<Long> executionIds(String jobName, String runKey) {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT e.job_execution_id
                FROM batch_job_execution e
                JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
                JOIN batch_job_execution_params p ON p.job_execution_id = e.job_execution_id
                WHERE i.job_name = ? AND p.parameter_name = 'runKey' AND p.parameter_value = ?
                ORDER BY e.job_execution_id
                """, Long.class, jobName, runKey);
    }

    private int executionCount(String jobName) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM batch_job_execution e
                JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
                WHERE i.job_name = ?
                """, Integer.class, jobName);
        return count == null ? 0 : count;
    }

    private Map<String, Object> task(String runKey, District district, String dealYm) {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM transaction_ingest_task WHERE run_key = ? AND lawd_code = ? AND deal_ym = ?",
                runKey, district.lawdCode, dealYm
        );
    }

    private Map<String, Object> apartmentTask(String runKey, District district) {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM apartment_ingest_task WHERE run_key = ? AND lawd_code = ?",
                runKey, district.lawdCode
        );
    }

    private int runningTaskCount(String runKey) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transaction_ingest_task WHERE run_key = ? AND status = 'RUNNING'",
                Integer.class, runKey
        );
    }

    private int fixtureTransactionCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq LIKE 'T164%'", Integer.class
        );
    }

    private int fixtureApartmentCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment WHERE complex_code LIKE 'T164%'", Integer.class
        );
    }

    private int pendingTransactionGapCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'", Integer.class
        );
    }

    private Map<String, Object> pendingGap(String reasonCode) {
        return jdbcTemplate.queryForMap("""
                SELECT gap_key, reason_code, matcher_version FROM ingest_gap
                WHERE data_type = 'TRANSACTION' AND status = 'PENDING' AND reason_code = ?
                """, reasonCode);
    }

    private Map<String, Object> gapByKey(String gapKey) {
        return jdbcTemplate.queryForMap(
                "SELECT status, resolved_by FROM ingest_gap WHERE data_type = 'TRANSACTION' AND gap_key = ?", gapKey
        );
    }

    private long insertRule(String aptSeq, long apartmentId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, '', ?) RETURNING id",
                Long.class, aptSeq, apartmentId
        );
    }

    private Map<String, Object> transactionByKey(String dedupKey) {
        return jdbcTemplate.queryForMap(
                "SELECT apartment_id, match_method FROM apartment_transaction WHERE dedup_key = ?", dedupKey
        );
    }

    private List<Map<String, Object>> transactionRows() {
        return jdbcTemplate.queryForList("""
                SELECT id, apartment_id, dedup_key, price, is_canceled, canceled_date, match_method, matcher_version,
                       collected_at, updated_at
                FROM apartment_transaction
                WHERE apt_seq LIKE 'T164%'
                ORDER BY id
                """);
    }

    private Map<String, Map<String, Object>> transactionRowsByKey() {
        Map<String, Map<String, Object>> rows = new HashMap<>();
        for (Map<String, Object> row : transactionRows()) {
            rows.put((String) row.get("dedup_key"), row);
        }
        return rows;
    }

    private List<Map<String, Object>> gapIdentityRows() {
        return jdbcTemplate.queryForList("""
                SELECT id, data_type, gap_key, status, reason_code FROM ingest_gap ORDER BY id
                """);
    }

    private static String dedupKey(AptTradeItem item) {
        return ((TradeNormalizer.Normalized) TradeNormalizer.normalize(item)).dedupKey();
    }

    private static List<AptTradeItem> concat(List<AptTradeItem> first, List<AptTradeItem> second) {
        List<AptTradeItem> result = new ArrayList<>(first);
        result.addAll(second);
        return result;
    }
}
