package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.MatchRuleRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleApplyResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleBlockReason;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRulePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ReprocessSummary;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.idleExplorer;
import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.runningExplorer;
import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * S15P31F104-207 수동 매칭 규칙 미리보기·적용·삭제를 실제 PostgreSQL(Flyway 전체)에서 검증한다(스펙 AC·I/O 매트릭스).
 * aptSeq {@code T207M-X} PENDING 결손 12건(101동 7, 102동 5, 2개월). 서비스는 Spring 없이 조립하고 적재 실행 여부는
 * JobExplorer mock으로 정한다({@link AdminTransactionPostgresFixtures}). 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class AdminMatchRulePreviewApplyPostgresTest {

    private static final String PREFIX = "T207M-";
    private static final String X = "T207M-X";
    private static final long ADMIN = 9L;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static AdminTransactionPostgresFixtures fixtures;
    private static JdbcTemplate jdbcTemplate;

    private AdminMatchRuleService service;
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
        fixtures = new AdminTransactionPostgresFixtures(dataSource);
        jdbcTemplate = fixtures.jdbc();
    }

    @BeforeEach
    void setUp() {
        service = fixtures.matchRuleService(idleExplorer());
        apartmentA = fixtures.apartment(PREFIX + "A", "수동등록에이");
        apartmentB = fixtures.apartment(PREFIX + "B", "수동등록비");
    }

    @AfterEach
    void cleanup() {
        fixtures.cleanup(PREFIX);
    }

    // ---------------------------------------------------------------------
    // 미리보기
    // ---------------------------------------------------------------------

    @Test
    void 저장_거래가_없으면_단지_전체_규칙이_12건을_덮고_적용_가능하다() {
        givenTwelveGaps();

        MatchRulePreviewResponse preview = service.preview(request("", apartmentA));

        assertThat(preview.pendingGapsCovered()).isEqualTo(12);
        assertThat(preview.pendingGapsNotCovered()).isZero();
        assertThat(preview.existingTransactionsAffected()).isZero();
        assertThat(preview.representable()).isTrue();
        assertThat(preview.blockReason()).isNull();
        assertThat(preview.splitComplexWarning()).isFalse();
        assertThat(preview.activeRule()).isNull();
        assertThat(ruleCount()).as("미리보기는 데이터를 바꾸지 않는다").isZero();
    }

    @Test
    void 동_규칙은_그_동_결손만_덮는다() {
        givenTwelveGaps();

        MatchRulePreviewResponse preview = service.preview(request("101", apartmentA));

        assertThat(preview.pendingGapsCovered()).isEqualTo(7);
        assertThat(preview.pendingGapsNotCovered()).isEqualTo(5);
        assertThat(preview.representable()).isTrue();
    }

    @Test
    void 다른_아파트로_저장된_거래가_있으면_적용_불가이고_적용은_409로_아무것도_바꾸지_않는다() {
        givenTwelveGaps();
        for (int floor = 1; floor <= 5; floor++) {
            fixtures.storedTransaction(X, "101", floor, apartmentB);
        }

        MatchRulePreviewResponse preview = service.preview(request("", apartmentA));
        Throwable thrown = catchThrowable(() -> service.apply(request("", apartmentA), ADMIN));

        assertThat(preview.existingTransactionsAffected()).isEqualTo(5);
        assertThat(preview.representable()).isFalse();
        assertThat(preview.blockReason()).isEqualTo(MatchRuleBlockReason.EXISTING_TRANSACTIONS_AFFECTED);
        assertBusiness(thrown, ErrorCode.MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED);
        assertThat(((BusinessException) thrown).getData()).containsEntry("existingTransactionsAffected", 5);
        assertThat(ruleCount()).isZero();
        assertThat(pendingCount()).isEqualTo(12);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ? AND apartment_id = ?",
                X, apartmentB)).isEqualTo(5);
    }

    @Test
    void 후보가_둘_이상이면_분할_단지_경고와_후보_id를_주고_적용은_막지_않는다() {
        String detail = "candidateApartmentIds=" + apartmentA + "," + apartmentB + " stage=ROAD_ADDRESS, candidates=2";
        fixtures.pendingGap(trade(X, "101", 9, 1), "AMBIGUOUS_MATCH", detail);
        fixtures.pendingGap(trade(X, "101", 9, 2), "AMBIGUOUS_MATCH", detail);

        MatchRulePreviewResponse preview = service.preview(request("", apartmentA));
        MatchRuleApplyResponse applied = service.apply(request("", apartmentA), ADMIN);

        assertThat(preview.splitComplexWarning()).isTrue();
        assertThat(preview.candidateApartmentIds()).containsExactly(apartmentA, apartmentB);
        assertThat(preview.representable()).isTrue();
        assertThat(applied.created()).isTrue();
        assertThat(applied.reprocess().resolved()).isEqualTo(2);
    }

    @Test
    void 저장_거래가_두_아파트에_걸쳐_있어도_분할_경고다() {
        givenTwelveGaps();
        fixtures.storedTransaction(X, "201", 1, apartmentA);
        fixtures.storedTransaction(X, "202", 1, apartmentB);

        MatchRulePreviewResponse preview = service.preview(request("101", apartmentA));

        assertThat(preview.splitComplexWarning()).isTrue();
        assertThat(preview.candidateApartmentIds()).containsExactly(apartmentA, apartmentB);
        assertThat(preview.existingTransactionsAffected()).as("101동 저장 거래는 없다").isZero();
    }

    @Test
    void 동_정보가_없는_결손뿐이면_동_규칙은_NOTHING_TO_COVER다() {
        fixtures.pendingGap(trade(X, "", 9, 1));
        fixtures.pendingGap(trade(X, "", 9, 2));

        MatchRulePreviewResponse preview = service.preview(request("101", apartmentA));
        Throwable thrown = catchThrowable(() -> service.apply(request("101", apartmentA), ADMIN));

        assertThat(preview.pendingGapsCovered()).isZero();
        assertThat(preview.pendingGapsNotCovered()).isEqualTo(2);
        assertThat(preview.blockReason()).isEqualTo(MatchRuleBlockReason.NOTHING_TO_COVER);
        assertBusiness(thrown, ErrorCode.MATCH_RULE_NOTHING_TO_COVER);
        assertThat(ruleCount()).isZero();
    }

    @Test
    void 대상_아파트가_없으면_404다() {
        givenTwelveGaps();

        assertBusiness(catchThrowable(() -> service.preview(request("", 987_654_321L))), ErrorCode.APARTMENT_NOT_FOUND);
        assertBusiness(catchThrowable(() -> service.apply(request("", 987_654_321L), ADMIN)), ErrorCode.APARTMENT_NOT_FOUND);
        assertThat(ruleCount()).isZero();
    }

    // ---------------------------------------------------------------------
    // 적용
    // ---------------------------------------------------------------------

    @Test
    void 적용하면_규칙_1행_결손_12건_RESOLVED_ADMIN_실거래_12행_MANUAL_RULE이다() {
        givenTwelveGaps();

        MatchRuleApplyResponse response = service.apply(request("", apartmentA), ADMIN);

        assertThat(response.created()).isTrue();
        assertThat(response.reprocess().status()).isEqualTo(ReprocessSummary.Status.COMPLETED);
        assertThat(response.reprocess().resolved()).isEqualTo(12);
        assertThat(jdbcTemplate.queryForMap("""
                SELECT apt_seq, apt_dong, apartment_id, created_by, deleted_at FROM apartment_match_rule WHERE id = ?
                """, response.ruleId())).containsEntry("apt_seq", X)
                .containsEntry("apt_dong", "")
                .containsEntry("apartment_id", apartmentA)
                .containsEntry("created_by", ADMIN)
                .containsEntry("deleted_at", null);
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM ingest_gap WHERE status = 'RESOLVED' AND resolved_by = 'ADMIN:9'
                """)).isEqualTo(12);
        assertThat(pendingCount()).isZero();
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM apartment_transaction
                WHERE apt_seq = ? AND apartment_id = ? AND match_method = 'MANUAL_RULE'
                """, X, apartmentA)).isEqualTo(12);
    }

    @Test
    void 동_규칙을_적용하면_그_동만_재처리한다() {
        givenTwelveGaps();

        MatchRuleApplyResponse response = service.apply(request("101", apartmentA), ADMIN);

        assertThat(response.reprocess().targeted()).isEqualTo(7);
        assertThat(response.reprocess().resolved()).isEqualTo(7);
        assertThat(pendingCount()).isEqualTo(5);
    }

    @Test
    void 비로그인_적용은_created_by_NULL이고_결손_처리자는_ADMIN_0이다() {
        givenTwelveGaps();

        MatchRuleApplyResponse response = service.apply(request("", apartmentA), null);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT created_by FROM apartment_match_rule WHERE id = ?", Long.class, response.ruleId()
        )).isNull();
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE resolved_by = 'ADMIN:0'")).isEqualTo(12);
    }

    @Test
    void 같은_요청을_두_번_하면_규칙은_1행이고_두_번째는_기존_규칙을_돌려준다() {
        givenTwelveGaps();

        MatchRuleApplyResponse first = service.apply(request("", apartmentA), ADMIN);
        MatchRuleApplyResponse second = service.apply(request("", apartmentA), ADMIN);

        assertThat(first.created()).isTrue();
        assertThat(second.created()).isFalse();
        assertThat(second.ruleId()).isEqualTo(first.ruleId());
        assertThat(second.reprocess().targeted()).as("이미 해결돼 다시 처리할 결손이 없다").isZero();
        assertThat(ruleCount()).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE status = 'RESOLVED'")).isEqualTo(12);
    }

    @Test
    void 같은_키의_규칙이_다른_아파트로_있으면_409다() {
        givenTwelveGaps();
        service.apply(request("", apartmentA), ADMIN);

        Throwable thrown = catchThrowable(() -> service.apply(request("", apartmentB), ADMIN));

        assertBusiness(thrown, ErrorCode.MATCH_RULE_CONFLICT);
        assertThat(ruleCount()).isEqualTo(1);
        assertThat(service.preview(request("", apartmentB)).activeRule().apartmentId()).isEqualTo(apartmentA);
    }

    @Test
    void 서로_다른_인스턴스가_동시에_같은_규칙을_적용해도_규칙은_1행이고_결손은_한_번씩만_해결된다() throws Exception {
        givenTwelveGaps();
        AdminMatchRuleService other = fixtures.matchRuleService(idleExplorer());
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<MatchRuleApplyResponse>> futures = new ArrayList<>();
            for (AdminMatchRuleService target : List.of(service, other)) {
                Callable<MatchRuleApplyResponse> task = () -> {
                    start.await();
                    return target.apply(request("", apartmentA), ADMIN);
                };
                futures.add(executor.submit(task));
            }
            start.countDown();
            List<MatchRuleApplyResponse> responses = new ArrayList<>();
            for (Future<MatchRuleApplyResponse> future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }

            assertThat(responses).extracting(MatchRuleApplyResponse::created).containsExactlyInAnyOrder(true, false);
            assertThat(responses).extracting(MatchRuleApplyResponse::ruleId).containsOnly(responses.get(0).ruleId());
            assertThat(responses.stream().mapToInt(response -> response.reprocess().resolved()).sum()).isEqualTo(12);
        } finally {
            executor.shutdownNow();
        }
        assertThat(ruleCount()).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE status = 'RESOLVED'")).isEqualTo(12);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ?", X)).isEqualTo(12);
    }

    @Test
    void 적재_실행_중이면_409이고_규칙을_만들지_않는다() {
        givenTwelveGaps();
        AdminMatchRuleService blocked = fixtures.matchRuleService(runningExplorer());

        assertBusiness(catchThrowable(() -> blocked.apply(request("", apartmentA), ADMIN)),
                ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING);
        assertThat(blocked.preview(request("", apartmentA)).ingestRunning()).isTrue();
        assertThat(ruleCount()).isZero();
        assertThat(pendingCount()).isEqualTo(12);
    }

    @Test
    void 재처리가_DB_오류로_실패해도_규칙은_남고_응답에_실패가_표시된다() {
        givenTwelveGaps();
        jdbcTemplate.execute("""
                ALTER TABLE ingest_gap ADD CONSTRAINT ck_test_207_reprocess_fail
                CHECK (resolved_by IS NULL OR resolved_by <> 'ADMIN:13')
                """);
        MatchRuleApplyResponse response;
        try {
            response = service.apply(request("", apartmentA), 13L);
        } finally {
            jdbcTemplate.execute("ALTER TABLE ingest_gap DROP CONSTRAINT ck_test_207_reprocess_fail");
        }

        assertThat(response.created()).isTrue();
        assertThat(response.reprocess().status()).isEqualTo(ReprocessSummary.Status.FAILED);
        assertThat(response.reprocess().failedWithError()).isPositive();
        assertThat(ruleCount()).isEqualTo(1);
        assertThat(pendingCount()).as("재처리 묶음은 롤백됐다").isEqualTo(12);
    }

    // ---------------------------------------------------------------------
    // 삭제
    // ---------------------------------------------------------------------

    @Test
    void 삭제_미리보기는_떼어낼_거래_수이고_삭제하면_거래를_떼어내_PENDING으로_되돌린다() {
        givenTwelveGaps();
        MatchRuleApplyResponse applied = service.apply(request("", apartmentA), ADMIN);

        assertThat(service.previewDelete(applied.ruleId()).attachedTransactions()).isEqualTo(12);
        MatchRuleDeleteResponse deleted = service.delete(applied.ruleId(), ADMIN);

        assertThat(deleted.status()).isEqualTo("DELETED");
        assertThat(deleted.detachedTransactions()).isEqualTo(12);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ?", X)).isZero();
        assertThat(pendingCount()).isEqualTo(12);
        assertThat(service.previewDelete(applied.ruleId()).deleted()).isTrue();
        assertThat(service.delete(applied.ruleId(), ADMIN).status()).isEqualTo("ALREADY_DELETED");
        assertBusiness(catchThrowable(() -> service.delete(987_654_321L, ADMIN)), ErrorCode.MATCH_RULE_NOT_FOUND);
    }

    // ---------------------------------------------------------------------

    /** aptSeq X: 101동 7건(8월 4, 9월 3), 102동 5건(8월 2, 9월 3). */
    private void givenTwelveGaps() {
        for (int floor = 1; floor <= 7; floor++) {
            fixtures.pendingGap(trade(X, "101", floor <= 4 ? 8 : 9, floor));
        }
        for (int floor = 1; floor <= 5; floor++) {
            fixtures.pendingGap(trade(X, "102", floor <= 2 ? 8 : 9, floor));
        }
    }

    private static MatchRuleRequest request(String aptDong, long apartmentId) {
        return new MatchRuleRequest(X, aptDong, apartmentId);
    }

    private int ruleCount() {
        return fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE apt_seq = ?", X);
    }

    private int pendingCount() {
        return fixtures.count("""
                SELECT COUNT(*) FROM ingest_gap WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
                  AND payload ->> 'aptSeq' = ?
                """, X);
    }

    private static void assertBusiness(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(expected));
    }
}
