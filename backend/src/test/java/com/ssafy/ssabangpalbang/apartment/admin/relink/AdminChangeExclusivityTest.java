package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentKaptAliasRepository;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeRepository;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeService;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.request.ApartmentMergeRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResultResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminExclusionService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminIngestOperations;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminMatchRuleService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.ExclusionCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.MatchRuleRequest;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionService;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.idleExplorer;
import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.runner;
import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.runningExplorer;
import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

/**
 * S15P31F104-226 동시 실행 차단: 적재 Job·결손 재처리 Step(Job 마지막 Step)·관리자 변경(207 규칙 적용·제외 생성, 238 병합, 226 재연결)은
 * 162 {@link IngestJobRunner#runExclusive} 잠금으로 한 번에 하나만 실행한다. TransactionSyncJob 실행 중이면 모두 409이고 변경이 없으며,
 * 재연결이 실행 중이면 다른 관리자 변경도 기다리지 않고 409다. 모든 서비스가 같은 {@link IngestJobRunner} 인스턴스(같은 JVM 잠금)를 쓴다.
 * 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class AdminChangeExclusivityTest {

    private static final String PREFIX = "T226E-";
    private static final String X = "T226E-X";
    private static final long ADMIN = 9L;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static RelinkPostgresFixtures fixtures;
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
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        fixtures = new RelinkPostgresFixtures(dataSource);
        jdbcTemplate = fixtures.jdbc();
    }

    @BeforeEach
    void setUp() {
        apartmentA = fixtures.apartment(PREFIX + "A", "알파단지", "서울특별시 강남구 개포로 100", "2004-06");
        apartmentB = fixtures.apartment(PREFIX + "B", "베타단지", "서울특별시 강남구 개포로 200", "2010-03");
        for (int floor = 1; floor <= 3; floor++) {
            fixtures.storedTransaction(
                    trade("엑스단지", X, "", LocalDate.of(2025, 8, floor), floor, null, null, null),
                    apartmentA, "ROAD_ADDRESS"
            );
        }
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM apartment_merge_history");
        jdbcTemplate.update("DELETE FROM apartment_kapt_alias");
        fixtures.cleanup(PREFIX);
    }

    @Test
    void TransactionSyncJob_실행_중이면_재연결_207_규칙_적용_제외_238_병합이_모두_409이고_변경이_없다() {
        IngestJobRunner runner = runner(runningExplorer());
        TransactionRelinkEngine engine = fixtures.engine(runner, 500);
        AdminMatchRuleService matchRuleService = matchRuleService(runner);
        AdminExclusionService exclusionService = exclusionService(runner);
        ApartmentMergeService mergeService = mergeService(runner);

        assertThat(code(() -> engine.execute(applyB(), ADMIN))).isEqualTo(ErrorCode.RELINK_INGEST_RUNNING);
        assertThat(code(() -> engine.executeNamePartialConversion("전환", ADMIN))).isEqualTo(ErrorCode.RELINK_INGEST_RUNNING);
        assertThat(code(() -> matchRuleService.apply(new MatchRuleRequest(X, "", apartmentB), ADMIN)))
                .isEqualTo(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING);
        assertThat(code(() -> exclusionService.create(
                new ExclusionCreateRequest("COMPLEX", null, X, "", "제외 사유"), ADMIN
        ))).isEqualTo(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING);
        assertThat(code(() -> mergeService.merge(new ApartmentMergeRequest(apartmentA, List.of(apartmentB)), ADMIN)))
                .isEqualTo(ErrorCode.APARTMENT_MERGE_INGEST_RUNNING);

        assertNothingChanged();
        assertThat(engine.preview(applyB()).ingestRunning()).as("미리보기는 막지 않고 안내만 한다").isTrue();
    }

    @Test
    void 재연결이_실행_중이면_207_규칙_적용_238_병합_다른_재연결이_기다리지_않고_409다() throws Exception {
        IngestJobRunner runner = runner(idleExplorer());
        CountDownLatch inBatch = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransactionRelinkRepository blocking = spy(new TransactionRelinkRepository(jdbcTemplate));
        doAnswer(invocation -> {
            inBatch.countDown();
            assertThat(release.await(30, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(blocking).findScopeTransactions(any(RelinkCommand.class), anyLong(), anyInt(), anyBoolean());
        TransactionRelinkEngine running = fixtures.engine(blocking, runner, 500);
        TransactionRelinkEngine other = fixtures.engine(runner, 500);
        AdminMatchRuleService matchRuleService = matchRuleService(runner);
        ApartmentMergeService mergeService = mergeService(runner);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<RelinkResultResponse> relink = executor.submit(() -> running.execute(applyB(), ADMIN));
            assertThat(inBatch.await(30, TimeUnit.SECONDS)).isTrue();

            assertThat(code(() -> matchRuleService.apply(new MatchRuleRequest("T226E-Z", "", apartmentB), ADMIN)))
                    .isEqualTo(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING);
            assertThat(code(() -> mergeService.merge(new ApartmentMergeRequest(apartmentA, List.of(apartmentB)), ADMIN)))
                    .isEqualTo(ErrorCode.APARTMENT_MERGE_INGEST_RUNNING);
            assertThat(code(() -> other.execute(applyB(), ADMIN))).isEqualTo(ErrorCode.RELINK_INGEST_RUNNING);
            assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE apt_seq = 'T226E-Z'")).isZero();
            assertThat(fixtures.count("SELECT COUNT(*) FROM apartment WHERE id = ?", apartmentB)).isEqualTo(1);

            release.countDown();
            RelinkResultResponse result = relink.get(60, TimeUnit.SECONDS);
            assertThat(result.status()).isEqualTo("SUCCEEDED");
            assertThat(result.counts().relinked()).isEqualTo(3);
            assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history")).as("뒤 재연결은 이력이 없다")
                    .isEqualTo(1);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    private void assertNothingChanged() {
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule")).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_exclusion_rule")).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history")).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_merge_history")).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment WHERE id IN (?, ?)", apartmentA, apartmentB))
                .isEqualTo(2);
        assertThat(fixtures.transactions(X)).hasSize(3).allSatisfy(row -> {
            assertThat(row.get("apartment_id")).isEqualTo(apartmentA);
            assertThat(row.get("match_method")).isEqualTo("ROAD_ADDRESS");
        });
    }

    private RelinkRequest applyB() {
        return new RelinkRequest(X, "", null, null, new RelinkRequest.Target("RULE_APPLY", apartmentB, null), "동시 실행 검증");
    }

    private AdminMatchRuleService matchRuleService(IngestJobRunner runner) {
        ApartmentMatchRuleRepository ruleRepository = new ApartmentMatchRuleRepository(jdbcTemplate);
        return new AdminMatchRuleService(
                new AdminTransactionGapRepository(jdbcTemplate),
                new IngestExclusionRuleRepository(jdbcTemplate),
                ruleRepository,
                new ApartmentMatchRuleDeletionService(
                        ruleRepository,
                        new TransactionUpsertRepository(jdbcTemplate),
                        new IngestGapRepository(jdbcTemplate),
                        OBJECT_MAPPER
                ),
                new AdminIngestOperations(runner, fixtures.reprocessor()),
                fixtures.transactionManager()
        );
    }

    private AdminExclusionService exclusionService(IngestJobRunner runner) {
        return new AdminExclusionService(
                new IngestExclusionService(new IngestExclusionRuleRepository(jdbcTemplate), new IngestGapRepository(jdbcTemplate),
                        new TransactionSourceRepository(jdbcTemplate)),
                new IngestExclusionRuleRepository(jdbcTemplate),
                new IngestGapRepository(jdbcTemplate),
                new AdminTransactionGapRepository(jdbcTemplate),
                new AdminIngestOperations(runner, fixtures.reprocessor())
        );
    }

    private ApartmentMergeService mergeService(IngestJobRunner runner) {
        return new ApartmentMergeService(
                new ApartmentMergeRepository(jdbcTemplate),
                new ApartmentKaptAliasRepository(jdbcTemplate),
                new ApartmentReferenceMover(jdbcTemplate),
                runner,
                fixtures.transactionManager(),
                OBJECT_MAPPER
        );
    }

    private static ErrorCode code(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(BusinessException.class);
        return ((BusinessException) thrown).getErrorCode();
    }
}
