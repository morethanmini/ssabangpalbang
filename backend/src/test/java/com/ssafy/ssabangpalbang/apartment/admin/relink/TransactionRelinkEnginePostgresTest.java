package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResultResponse;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.run.InterruptedExecutionRecovery;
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
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.idleExplorer;
import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.runner;
import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/**
 * S15P31F104-226 재연결 엔진을 실제 PostgreSQL(Flyway 전체)에서 검증한다(스펙 AC·I/O 매트릭스): 규칙 적용(기간 전체·동 범위),
 * 규칙 적용·수정·해제의 기간 거부와 재판정 기간 제한(2026-10-26 결정 D2), 범위 밖 불변, 규칙 해제(D2·원문으로 다른 후보 복구, 미리보기
 * ruleDetachCount ↔ 실행 recoveredTo 대조), 규칙 수정, 원문 없음, 부분 실패 → PARTIAL → 재시도 SUCCEEDED(중복 변경 없음), 재시도 목표 무효
 * → FAILED, 기동 시 정리의 RUNNING 이력 정리, 배포 시 NAME_PARTIAL 전환, 규칙 충돌(relinkRequest 안내)·범위 오류. 서비스는 Spring 없이
 * 조립하고 적재 실행 여부는 JobExplorer mock이다.
 * 아파트 A(알파)·B(베타)·C(감마)는 개포동의 서로 다른 도로명 주소다. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class TransactionRelinkEnginePostgresTest {

    private static final String PREFIX = "T226R-";
    private static final String X = "T226R-X";
    private static final String Y = "T226R-Y";
    private static final long ADMIN = 9L;
    private static final int BATCH = 40;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static RelinkPostgresFixtures fixtures;
    private static JdbcTemplate jdbcTemplate;

    private TransactionRelinkEngine engine;
    private long apartmentA;
    private long apartmentB;
    private long apartmentC;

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
        engine = fixtures.engine(runner(idleExplorer()), BATCH);
        apartmentA = fixtures.apartment(PREFIX + "A", "알파단지", "서울특별시 강남구 개포로 100", "2004-06");
        apartmentB = fixtures.apartment(PREFIX + "B", "베타단지", "서울특별시 강남구 개포로 200", "2010-03");
        apartmentC = fixtures.apartment(PREFIX + "C", "감마단지", "서울특별시 강남구 개포로 300", "2015-09");
    }

    @AfterEach
    void cleanup() {
        fixtures.cleanup(PREFIX);
    }

    // ---------------------------------------------------------------------
    // 규칙 적용
    // ---------------------------------------------------------------------

    @Test
    void 규칙_적용_기간_전체면_100건이_모두_B_MANUAL_RULE이고_이력_SUCCEEDED_항목_100건이다() {
        List<LocalDate> dates = hundredDates();
        for (int index = 0; index < dates.size(); index++) {
            fixtures.storedTransaction(xTrade("", dates.get(index), index + 1), apartmentA, "ROAD_ADDRESS");
        }
        fixtures.pendingGap(xTrade("", LocalDate.of(2025, 3, 3), 500), "APARTMENT_NOT_FOUND");
        String outOfScope = fixtures.storedTransaction(
                trade("와이단지", Y, "", LocalDate.of(2025, 1, 5), 3, null, null, null), apartmentA, "ROAD_ADDRESS"
        );
        RelinkRequest request = request(X, "", null, null, "RULE_APPLY", apartmentB, null);

        RelinkPreviewResponse preview = engine.preview(request);

        assertThat(preview.targetTransactions()).isEqualTo(100);
        assertThat(preview.changes()).containsExactly(new RelinkPreviewResponse.Change(apartmentA, apartmentB, 100));
        assertThat(preview.detachCount()).isZero();
        assertThat(preview.pendingRecoverable()).isEqualTo(1);
        assertThat(preview.skippedNoSource()).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule")).as("미리보기는 바꾸지 않는다").isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history")).isZero();

        RelinkResultResponse result = engine.execute(request, ADMIN);

        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.counts().scanned()).isEqualTo(100);
        assertThat(result.counts().relinked()).isEqualTo(100);
        assertThat(result.counts().recovery().resolved()).isEqualTo(1);
        assertThat(fixtures.transactions(X)).hasSize(101).allSatisfy(row -> {
            assertThat(row.get("apartment_id")).isEqualTo(apartmentB);
            assertThat(row.get("match_method")).isEqualTo("MANUAL_RULE");
            assertThat(row.get("matcher_version")).isEqualTo("match-v2");
        });
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM apartment_match_rule
                WHERE id = ? AND apt_seq = ? AND apt_dong = '' AND apartment_id = ? AND deleted_at IS NULL AND created_by = 9
                """, result.ruleId(), X, apartmentB)).isEqualTo(1);
        Map<String, Object> history = fixtures.history(result.historyId());
        assertThat(history).containsEntry("status", "SUCCEEDED")
                .containsEntry("operation", "RULE_APPLY")
                .containsEntry("rule_changed", true)
                .containsEntry("transactions_done", true)
                .containsEntry("recovery_done", true)
                .containsEntry("requested_by", "ADMIN:9");
        assertThat(history.get("finished_at")).isNotNull();
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM transaction_relink_item
                WHERE history_id = ? AND result = 'RELINKED' AND before_apartment_id = ? AND after_apartment_id = ?
                """, result.historyId(), apartmentA, apartmentB)).isEqualTo(100);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_item WHERE history_id = ?", result.historyId()))
                .isEqualTo(100);
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM apartment_transaction
                WHERE dedup_key = ? AND apartment_id = ? AND match_method = 'ROAD_ADDRESS'
                """, outOfScope, apartmentA)).as("범위 밖 거래는 바꾸지 않는다").isEqualTo(1);
    }

    @Test
    void 규칙_적용과_수정은_기간을_받지_않아_400이고_규칙과_이력을_만들지_않는다() {
        long rule = fixtures.rule(X, "", apartmentB);
        fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 2, 1), 1), apartmentB, "MANUAL_RULE");

        BusinessException applyFrom = businessException(
                () -> engine.execute(request(Y, "", "202401", null, "RULE_APPLY", apartmentB, null), ADMIN)
        );
        BusinessException applyPreview = businessException(
                () -> engine.preview(request(Y, "", null, "202412", "RULE_APPLY", apartmentB, null))
        );
        BusinessException update = businessException(
                () -> engine.execute(request(X, "", "202401", "202412", "RULE_UPDATE", apartmentC, rule), ADMIN)
        );

        assertThat(applyFrom.getErrorCode()).isEqualTo(ErrorCode.RELINK_SCOPE_INVALID);
        assertThat(applyFrom.getData()).containsEntry("field", "fromYm");
        assertThat(applyPreview.getErrorCode()).isEqualTo(ErrorCode.RELINK_SCOPE_INVALID);
        assertThat(applyPreview.getData()).containsEntry("field", "toYm");
        assertThat(update.getErrorCode()).isEqualTo(ErrorCode.RELINK_SCOPE_INVALID);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule")).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE id = ? AND deleted_at IS NULL"
                + " AND apartment_id = ?", rule, apartmentB)).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history")).isZero();
        assertThat(fixtures.transactions(X)).singleElement()
                .satisfies(row -> assertThat(row.get("apartment_id")).isEqualTo(apartmentB));
    }

    @Test
    void 재판정은_기간을_202401부터로_제한하면_그_이전_거래는_A로_남는다() {
        List<LocalDate> dates = hundredDates();
        for (int index = 0; index < dates.size(); index++) {
            // 원문 도로명이 C 주소라 재판정하면 C로 옮겨진다.
            fixtures.storedTransactionWithSource(
                    trade("엑스단지", X, "", dates.get(index), index + 1, "개포로", "00300", "2015"),
                    apartmentA, "ROAD_ADDRESS"
            );
        }
        long expectedMoved = dates.stream().filter(date -> !date.isBefore(LocalDate.of(2024, 1, 1))).count();
        RelinkRequest request = request(X, "", "202401", null, "REMATCH", null, null);

        RelinkPreviewResponse preview = engine.preview(request);
        RelinkResultResponse result = engine.execute(request, ADMIN);

        assertThat(preview.targetTransactions()).isEqualTo((int) expectedMoved);
        assertThat(preview.changes()).containsExactly(
                new RelinkPreviewResponse.Change(apartmentA, apartmentC, (int) expectedMoved)
        );
        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.counts().relinked()).isEqualTo((int) expectedMoved);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule")).as("재판정은 규칙을 만들지 않는다").isZero();
        assertThat(fixtures.transactions(X)).allSatisfy(row -> {
            LocalDate dealDate = ((Date) row.get("deal_date")).toLocalDate();
            if (dealDate.isBefore(LocalDate.of(2024, 1, 1))) {
                assertThat(row.get("apartment_id")).isEqualTo(apartmentA);
                assertThat(row.get("matcher_version")).as("기간 밖은 그대로").isEqualTo("match-v1");
            } else {
                assertThat(row.get("apartment_id")).isEqualTo(apartmentC);
                assertThat(row.get("match_method")).isEqualTo("ROAD_ADDRESS");
            }
        });
    }

    @Test
    void 동_범위는_그_동_거래만_바꾸고_동_규칙을_만든다() {
        for (int floor = 1; floor <= 6; floor++) {
            String dong = floor <= 4 ? "101" : "102";
            fixtures.storedTransaction(xTrade(dong, LocalDate.of(2025, 2, floor), floor), apartmentA, "ROAD_ADDRESS");
        }

        RelinkResultResponse result = engine.execute(request(X, "101", null, null, "RULE_APPLY", apartmentB, null), ADMIN);

        assertThat(result.counts().relinked()).isEqualTo(4);
        assertThat(fixtures.transactions(X)).allSatisfy(row -> assertThat(row.get("apartment_id"))
                .isEqualTo("101".equals(row.get("apt_dong")) ? apartmentB : apartmentA));
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE apt_dong = '101' AND apartment_id = ?",
                apartmentB)).isEqualTo(1);
    }

    @Test
    void 같은_키_규칙이_다른_아파트면_409이고_이력을_만들지_않는다() {
        fixtures.rule(X, "", apartmentB);
        fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 2, 1), 1), apartmentB, "MANUAL_RULE");

        BusinessException exception = businessException(
                () -> engine.execute(request(X, "", null, null, "RULE_APPLY", apartmentC, null), ADMIN)
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.MATCH_RULE_CONFLICT);
        assertThat(exception.getData()).doesNotContainKey("suggestedTarget").containsEntry("relinkPreviewPath",
                "/api/v1/admin/apartment/relinks/preview");
        assertThat(exception.getData().get("relinkRequest")).isEqualTo(Map.of(
                "aptSeq", X,
                "aptDong", "",
                "target", Map.of("type", "RULE_UPDATE", "ruleId", exception.getData().get("ruleId"),
                        "apartmentId", apartmentC)
        ));
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history")).isZero();
        assertThat(fixtures.transactions(X)).singleElement()
                .satisfies(row -> assertThat(row.get("apartment_id")).isEqualTo(apartmentB));
    }

    // ---------------------------------------------------------------------
    // 규칙 수정·해제
    // ---------------------------------------------------------------------

    @Test
    void 규칙_수정은_옛_규칙을_지우고_새_규칙으로_붙어_있던_거래를_옮긴다() {
        long oldRule = fixtures.rule(X, "", apartmentB);
        for (int floor = 1; floor <= 4; floor++) {
            fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 4, floor), floor), apartmentB, "MANUAL_RULE");
        }

        RelinkResultResponse result = engine.execute(request(X, "", null, null, "RULE_UPDATE", apartmentC, oldRule), ADMIN);

        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.ruleId()).isNotEqualTo(oldRule);
        assertThat(result.counts().relinked()).isEqualTo(4);
        assertThat(fixtures.transactions(X)).hasSize(4).allSatisfy(row -> {
            assertThat(row.get("apartment_id")).isEqualTo(apartmentC);
            assertThat(row.get("match_method")).isEqualTo("MANUAL_RULE");
        });
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE id = ? AND deleted_at IS NOT NULL",
                oldRule)).as("옛 규칙은 지운 규칙(자동 매칭 금지 표시)으로 남는다").isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE id = ? AND apartment_id = ?"
                + " AND deleted_at IS NULL", result.ruleId(), apartmentC)).isEqualTo(1);
    }

    @Test
    void 규칙_해제는_붙어_있던_거래를_결손으로_떼어내고_원문으로_다른_후보만_복구하며_원문과_이력은_남는다() {
        long rule = fixtures.rule(X, "", apartmentB);
        // 원문 없음 3건, 원문이 B 주소(지운 규칙이 막음) 2건, 원문이 C 주소(다른 유효 후보) 1건
        for (int floor = 1; floor <= 3; floor++) {
            fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 5, floor), floor), apartmentB, "MANUAL_RULE");
        }
        for (int floor = 4; floor <= 5; floor++) {
            fixtures.storedTransactionWithSource(
                    trade("엑스단지", X, "", LocalDate.of(2025, 5, floor), floor, "개포로", "00200", "2010"),
                    apartmentB, "MANUAL_RULE"
            );
        }
        String toC = fixtures.storedTransactionWithSource(
                trade("엑스단지", X, "", LocalDate.of(2025, 5, 6), 6, "개포로", "00300", "2015"),
                apartmentB, "MANUAL_RULE"
        );
        RelinkRequest request = request(X, "", null, null, "RULE_RELEASE", null, rule);

        RelinkPreviewResponse preview = engine.preview(request);
        assertThat(preview.targetTransactions()).isEqualTo(6);
        assertThat(preview.detachCount()).isEqualTo(5);
        assertThat(preview.detachReasons()).containsEntry("APARTMENT_NOT_FOUND", 5);
        assertThat(preview.changes()).containsExactly(new RelinkPreviewResponse.Change(apartmentB, apartmentC, 1));
        assertThat(preview.ruleDetachCount()).isEqualTo(6);

        RelinkResultResponse result = engine.execute(request, ADMIN);

        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.ruleId()).isEqualTo(rule);
        assertThat(result.counts().ruleDetached()).isEqualTo(6);
        assertThat(result.counts().recovery().resolved()).isEqualTo(1);
        assertThat(result.counts().recovery().stillFailed()).isEqualTo(5);
        assertThat(result.counts().ruleDetached()).as("미리보기 ruleDetachCount와 같다").isEqualTo(preview.ruleDetachCount());
        assertThat(result.counts().recoveredTo()).as("미리보기 changes(B→C 1)와 같다")
                .containsExactly(new RelinkCounts.RecoveredTo(apartmentC, 1));
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE id = ? AND deleted_at IS NOT NULL", rule))
                .isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apartment_id = ?", apartmentB))
                .as("아파트 B 상세·지도·최근 거래 조회에 나오지 않는다").isZero();
        assertThat(fixtures.transactions(X)).singleElement().satisfies(row -> {
            assertThat(row.get("dedup_key")).isEqualTo(toC);
            assertThat(row.get("apartment_id")).isEqualTo(apartmentC);
            assertThat(row.get("match_method")).isEqualTo("ROAD_ADDRESS");
        });
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM ingest_gap
                WHERE data_type = 'TRANSACTION' AND status = 'PENDING' AND payload ->> 'aptSeq' = ?
                  AND reason_code = 'APARTMENT_NOT_FOUND'
                """, X)).isEqualTo(5);
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM ingest_gap
                WHERE status = 'PENDING' AND payload ->> 'aptSeq' = ? AND payload ->> 'aptNm' = '엑스단지'
                """, X)).as("원문이 있는 결손 payload는 원문으로 바뀐다").isEqualTo(2);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_source_record")).as("원문은 지우지 않는다").isEqualTo(3);
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM transaction_relink_item
                WHERE history_id = ? AND result = 'DETACHED' AND before_apartment_id = ? AND after_apartment_id IS NULL
                """, result.historyId(), apartmentB)).isEqualTo(6);
    }

    @Test
    void 규칙_해제는_기간을_둘_수_없고_규칙_키가_범위와_다르면_400이다() {
        long rule = fixtures.rule(X, "", apartmentB);

        BusinessException withPeriod = businessException(
                () -> engine.execute(request(X, "", "202401", null, "RULE_RELEASE", null, rule), ADMIN)
        );
        BusinessException otherDong = businessException(
                () -> engine.preview(request(X, "101", null, null, "RULE_RELEASE", null, rule))
        );

        assertThat(withPeriod.getErrorCode()).isEqualTo(ErrorCode.RELINK_SCOPE_INVALID);
        assertThat(withPeriod.getData()).containsEntry("field", "fromYm");
        assertThat(otherDong.getErrorCode()).isEqualTo(ErrorCode.RELINK_SCOPE_INVALID);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE deleted_at IS NULL")).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history")).isZero();
    }

    // ---------------------------------------------------------------------
    // 재판정·원문 없음
    // ---------------------------------------------------------------------

    @Test
    void 원문_없는_거래는_재판정하지_않고_skippedNoSource로_센다() {
        for (int floor = 1; floor <= 5; floor++) {
            fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 6, floor), floor), apartmentA, "ROAD_ADDRESS");
        }
        String moved = fixtures.storedTransactionWithSource(
                trade("엑스단지", X, "", LocalDate.of(2025, 6, 9), 9, "개포로", "00300", "2015"),
                apartmentA, "ROAD_ADDRESS"
        );
        RelinkRequest request = request(X, "", null, null, "REMATCH", null, null);

        assertThat(engine.preview(request).skippedNoSource()).isEqualTo(5);
        RelinkResultResponse result = engine.execute(request, ADMIN);

        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.counts().skippedNoSource()).isEqualTo(5);
        assertThat(result.counts().relinked()).isEqualTo(1);
        assertThat(fixtures.transactions(X)).allSatisfy(row -> {
            if (moved.equals(row.get("dedup_key"))) {
                assertThat(row.get("apartment_id")).isEqualTo(apartmentC);
            } else {
                assertThat(row.get("apartment_id")).isEqualTo(apartmentA);
                assertThat(row.get("matcher_version")).as("바꾸지 않는다").isEqualTo("match-v1");
            }
        });
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_item WHERE history_id = ?"
                + " AND result = 'SKIPPED_NO_SOURCE'", result.historyId())).isEqualTo(5);
    }

    // ---------------------------------------------------------------------
    // 부분 실패·재시도
    // ---------------------------------------------------------------------

    @Test
    void 세_번째_묶음이_실패하면_앞_두_묶음만_반영되고_PARTIAL이며_재시도로_중복_없이_SUCCEEDED가_된다() {
        for (int floor = 1; floor <= 10; floor++) {
            fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 7, floor), floor), apartmentA, "ROAD_ADDRESS");
        }
        TransactionRelinkRepository failing = spy(new TransactionRelinkRepository(jdbcTemplate));
        doCallRealMethod()
                .doCallRealMethod()
                .doThrow(new DataAccessResourceFailureException("세 번째 묶음 실패 주입"))
                .when(failing).insertItems(anyLong(), anyList());
        TransactionRelinkEngine failingEngine = fixtures.engine(failing, runner(idleExplorer()), 4);

        RelinkResultResponse partial = failingEngine.execute(
                request(X, "", null, null, "RULE_APPLY", apartmentB, null), ADMIN
        );

        assertThat(partial.status()).isEqualTo("PARTIAL");
        assertThat(partial.counts().relinked()).isEqualTo(8);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ? AND apartment_id = ?",
                X, apartmentB)).isEqualTo(8);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ? AND apartment_id = ?",
                X, apartmentA)).isEqualTo(2);
        Map<String, Object> history = fixtures.history(partial.historyId());
        assertThat(history).containsEntry("status", "PARTIAL")
                .containsEntry("rule_changed", true)
                .containsEntry("transactions_done", false);
        assertThat((String) history.get("last_error")).contains("DataAccessResourceFailureException");
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_item WHERE history_id = ?", partial.historyId()))
                .isEqualTo(8);

        RelinkResultResponse retried = fixtures.engine(runner(idleExplorer()), 4).retry(partial.historyId(), ADMIN);

        assertThat(retried.status()).isEqualTo("SUCCEEDED");
        assertThat(retried.historyId()).isEqualTo(partial.historyId());
        assertThat(retried.counts().relinked()).isEqualTo(10);
        assertThat(fixtures.transactions(X)).hasSize(10)
                .allSatisfy(row -> assertThat(row.get("apartment_id")).isEqualTo(apartmentB));
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_item WHERE history_id = ?", partial.historyId()))
                .isEqualTo(10);
        assertThat(fixtures.count("SELECT COUNT(DISTINCT dedup_key) FROM transaction_relink_item WHERE history_id = ?",
                partial.historyId())).as("중복 변경 없음").isEqualTo(10);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_match_rule WHERE apt_seq = ?", X))
                .as("재시도는 규칙을 다시 만들지 않는다").isEqualTo(1);
        assertThat(fixtures.history(partial.historyId())).containsEntry("status", "SUCCEEDED")
                .containsEntry("attempt_count", 2);

        BusinessException again = businessException(() -> engine.retry(partial.historyId(), ADMIN));
        assertThat(again.getErrorCode()).isEqualTo(ErrorCode.RELINK_HISTORY_NOT_RETRYABLE);
        BusinessException missing = businessException(() -> engine.retry(987_654L, ADMIN));
        assertThat(missing.getErrorCode()).isEqualTo(ErrorCode.RELINK_HISTORY_NOT_FOUND);
    }

    @Test
    void 재시도_전에_만든_규칙이_지워졌으면_FAILED로_끝내고_409_RELINK_TARGET_INVALID이며_거래를_바꾸지_않는다() {
        for (int floor = 1; floor <= 10; floor++) {
            fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 8, floor), floor), apartmentA, "ROAD_ADDRESS");
        }
        TransactionRelinkRepository failing = spy(new TransactionRelinkRepository(jdbcTemplate));
        doCallRealMethod()
                .doThrow(new DataAccessResourceFailureException("두 번째 묶음 실패 주입"))
                .when(failing).insertItems(anyLong(), anyList());
        RelinkResultResponse partial = fixtures.engine(failing, runner(idleExplorer()), 4).execute(
                request(X, "", null, null, "RULE_APPLY", apartmentB, null), ADMIN
        );
        assertThat(partial.status()).isEqualTo("PARTIAL");
        // 그 사이 다른 관리자가 규칙을 지웠다(207 삭제와 같은 소프트 삭제).
        jdbcTemplate.update("UPDATE apartment_match_rule SET deleted_at = now() WHERE id = ?", partial.ruleId());

        BusinessException exception = businessException(
                () -> fixtures.engine(runner(idleExplorer()), 4).retry(partial.historyId(), ADMIN)
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.RELINK_TARGET_INVALID);
        assertThat(exception.getData()).containsEntry("historyId", partial.historyId())
                .containsEntry("cause", "RULE_DELETED");
        Map<String, Object> history = fixtures.history(partial.historyId());
        assertThat(history).containsEntry("status", "FAILED")
                .containsEntry("last_error", "RELINK_TARGET_INVALID:RULE_DELETED")
                .containsEntry("attempt_count", 1);
        assertThat(history.get("finished_at")).isNotNull();
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ? AND apartment_id = ?",
                X, apartmentB)).as("재시도가 남은 거래를 옮기지 않는다").isEqualTo(4);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ? AND apartment_id = ?",
                X, apartmentA)).isEqualTo(6);
    }

    @Test
    void 재시도_전에_규칙이_다른_아파트를_가리키면_목표가_바뀐_것으로_보고_FAILED다() {
        for (int floor = 1; floor <= 6; floor++) {
            fixtures.storedTransaction(xTrade("", LocalDate.of(2025, 9, floor), floor), apartmentA, "ROAD_ADDRESS");
        }
        TransactionRelinkRepository failing = spy(new TransactionRelinkRepository(jdbcTemplate));
        doThrow(new DataAccessResourceFailureException("첫 묶음 실패 주입"))
                .when(failing).insertItems(anyLong(), anyList());
        RelinkResultResponse partial = fixtures.engine(failing, runner(idleExplorer()), 4).execute(
                request(X, "", null, null, "RULE_APPLY", apartmentB, null), ADMIN
        );
        assertThat(partial.status()).as("규칙은 커밋됐다").isEqualTo("PARTIAL");
        // 238 병합처럼 규칙의 아파트가 바뀌었다.
        jdbcTemplate.update("UPDATE apartment_match_rule SET apartment_id = ? WHERE id = ?", apartmentC, partial.ruleId());

        BusinessException exception = businessException(() -> engine.retry(partial.historyId(), ADMIN));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.RELINK_TARGET_INVALID);
        assertThat(exception.getData()).containsEntry("cause", "RULE_TARGET_CHANGED");
        assertThat(fixtures.history(partial.historyId())).containsEntry("status", "FAILED");
        assertThat(fixtures.transactions(X)).allSatisfy(row -> assertThat(row.get("apartment_id")).isEqualTo(apartmentA));
    }

    @Test
    void 기동_시_정리는_RUNNING_재연결_이력을_커밋_여부에_따라_PARTIAL_또는_FAILED_INTERRUPTED로_끝낸다() {
        long untouched = runningHistory(false);
        long ruleChanged = runningHistory(true);
        long succeeded = fixtures.jdbc().queryForObject("""
                INSERT INTO transaction_relink_history (
                    operation, apt_seq, apt_dong, scope, target, reason, status, transactions_done, recovery_done,
                    requested_by, finished_at
                ) VALUES ('REMATCH', ?, '', '{}'::jsonb, '{"type":"REMATCH"}'::jsonb, '완료', 'SUCCEEDED', TRUE, TRUE,
                          'ADMIN:9', now())
                RETURNING id
                """, Long.class, X);
        InterruptedExecutionRecovery recovery = new InterruptedExecutionRecovery(
                idleExplorer(),
                mock(JobRepository.class),
                mock(IngestTaskLedgerRepository.class),
                runner(idleExplorer()),
                new TransactionRelinkRepository(jdbcTemplate)
        );

        recovery.onApplicationReady();

        assertThat(fixtures.history(untouched)).containsEntry("status", "FAILED")
                .containsEntry("last_error", InterruptedExecutionRecovery.INTERRUPTED_ERROR_CODE);
        assertThat(fixtures.history(untouched).get("finished_at")).isNotNull();
        assertThat(fixtures.history(ruleChanged)).containsEntry("status", "PARTIAL")
                .containsEntry("last_error", InterruptedExecutionRecovery.INTERRUPTED_ERROR_CODE);
        assertThat(fixtures.history(succeeded)).containsEntry("status", "SUCCEEDED")
                .containsEntry("last_error", null);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history WHERE status = 'RUNNING'")).isZero();
    }

    // ---------------------------------------------------------------------
    // 배포 시 NAME_PARTIAL 전환
    // ---------------------------------------------------------------------

    @Test
    void 저장된_NAME_PARTIAL_20건을_전환하면_모두_REVIEW_REQUIRED_결손이_되고_이력_1건이며_다시_돌려도_같다() {
        long gaepoXi = fixtures.apartment(PREFIX + "G", "개포자이아파트", "서울특별시 강남구 개포로109길 69", "2004-06");
        for (int floor = 1; floor <= 15; floor++) {
            fixtures.storedTransactionWithSource(
                    trade("개포자이르네", PREFIX + "P", "", LocalDate.of(2023, 5, floor), floor, "언주로7길", "00006", "2022"),
                    gaepoXi, "NAME_PARTIAL"
            );
        }
        for (int floor = 16; floor <= 20; floor++) {
            fixtures.storedTransaction(
                    trade("개포자이르네", PREFIX + "P", "", LocalDate.of(2023, 6, floor), floor, "언주로7길", "00006", "2022"),
                    gaepoXi, "NAME_PARTIAL"
            );
        }
        fixtures.storedTransaction(xTrade("", LocalDate.of(2023, 6, 1), 1), apartmentA, "ROAD_ADDRESS");

        RelinkPreviewResponse preview = engine.previewNamePartialConversion();
        assertThat(preview.targetTransactions()).isEqualTo(20);
        assertThat(preview.detachCount()).isEqualTo(20);
        assertThat(preview.detachReasons()).containsEntry("REVIEW_REQUIRED", 20);

        RelinkResultResponse result = engine.executeNamePartialConversion("match-v2 배포 전환", ADMIN);

        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.operation()).isEqualTo("NAME_PARTIAL_CONVERSION");
        assertThat(result.counts().detached()).isEqualTo(20);
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE match_method = 'NAME_PARTIAL'"))
                .as("정합성 점검 I12: NAME_PARTIAL 저장 거래 0건").isZero();
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM ingest_gap
                WHERE status = 'PENDING' AND reason_code = 'REVIEW_REQUIRED' AND matcher_version = 'match-v2'
                  AND reason_detail LIKE ?
                """, "candidateApartmentIds=" + gaepoXi + "%")).isEqualTo(20);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_history WHERE operation = 'NAME_PARTIAL_CONVERSION'"))
                .isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_relink_item WHERE history_id = ?"
                + " AND result = 'DETACHED' AND gap_reason_code = 'REVIEW_REQUIRED'", result.historyId())).isEqualTo(20);
        assertThat(fixtures.transactions(X)).as("다른 방식 거래는 그대로").singleElement()
                .satisfies(row -> assertThat(row.get("match_method")).isEqualTo("ROAD_ADDRESS"));

        RelinkResultResponse again = engine.executeNamePartialConversion("다시 실행", ADMIN);
        assertThat(again.status()).isEqualTo("SUCCEEDED");
        assertThat(again.counts().scanned()).isZero();
    }

    // ---------------------------------------------------------------------
    // 도우미
    // ---------------------------------------------------------------------

    /** 서버 중단으로 RUNNING에 남은 재판정 이력(SQL로 재현). */
    private long runningHistory(boolean ruleChanged) {
        return fixtures.jdbc().queryForObject("""
                INSERT INTO transaction_relink_history (
                    operation, apt_seq, apt_dong, scope, target, reason, status, rule_changed, requested_by
                ) VALUES ('REMATCH', ?, '', '{}'::jsonb, '{"type":"REMATCH"}'::jsonb, '중단', 'RUNNING', ?, 'ADMIN:9')
                RETURNING id
                """, Long.class, X, ruleChanged);
    }

    /** 2021-01-04부터 21일 간격 100개(2026년까지 걸친다). */
    private static List<LocalDate> hundredDates() {
        List<LocalDate> dates = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            dates.add(LocalDate.of(2021, 1, 4).plusDays(index * 21L));
        }
        return dates;
    }

    /** aptSeq X 거래(원문 이름·도로명은 어떤 아파트와도 맞지 않음). */
    private static AptTradeItem xTrade(String aptDong, LocalDate dealDate, int floor) {
        return trade("엑스단지", X, aptDong, dealDate, floor, null, null, null);
    }

    private static RelinkRequest request(
            String aptSeq,
            String aptDong,
            String fromYm,
            String toYm,
            String type,
            Long apartmentId,
            Long ruleId
    ) {
        return new RelinkRequest(aptSeq, aptDong, fromYm, toYm, new RelinkRequest.Target(type, apartmentId, ruleId),
                "테스트 재연결");
    }

    private static BusinessException businessException(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(BusinessException.class);
        return (BusinessException) thrown;
    }
}
