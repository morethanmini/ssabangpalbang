package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.ExclusionCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionCreateResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ReprocessSummary;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TradeReadItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncProcessor;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncWriter;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncWriter.WriteResult;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.idleExplorer;
import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.runningExplorer;
import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * S15P31F104-207 결손 제외 규칙을 실제 PostgreSQL(Flyway 전체)에서 검증한다: 생성(PENDING → IGNORED·규칙 id), 다음 수집에서
 * 결손·저장 없이 {@code excluded_count}로만 셈(원장 불변식), 해제(IGNORED → PENDING·즉시 재처리, 같은 키 PENDING 우선),
 * 해제 시 원문으로 결손 재생성(2026-10-26 결정 D3: 저장·PENDING·다른 제외 키 제외, gap_key별 최신 원문, 즉시 재처리),
 * 저장 거래 있는 범위 409, 반복 생성, 재처리의 제외 판정, 적재 실행 중 409. 수집은 160 Processor·Writer를 Chunk 트랜잭션으로
 * 직접 호출한다. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class IngestExclusionPostgresTest {

    private static final String PREFIX = "T207E-";
    private static final String Y = "T207E-Y";
    private static final String Z = "T207E-Z";
    private static final long ADMIN = 9L;
    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static AdminTransactionPostgresFixtures fixtures;
    private static JdbcTemplate jdbcTemplate;
    private static TransactionTemplate transactionTemplate;

    private AdminExclusionService service;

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
        transactionTemplate = new TransactionTemplate(fixtures.transactionManager());
    }

    @BeforeEach
    void setUp() {
        service = fixtures.exclusionService(idleExplorer());
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        fixtures.cleanup(PREFIX);
    }

    @Test
    void 단지_제외를_만들면_그_aptSeq_PENDING_결손이_모두_IGNORED가_되고_규칙_id가_남는다() {
        for (int floor = 1; floor <= 3; floor++) {
            fixtures.pendingGap(trade(Y, "101", 9, floor));
        }
        long other = fixtures.pendingGap(trade(Z, "101", 9, 1));

        ExclusionCreateResponse response = service.create(complex(Y, null), ADMIN);

        assertThat(response.created()).isTrue();
        assertThat(response.ignoredGaps()).isEqualTo(3);
        assertThat(jdbcTemplate.queryForList("""
                SELECT status, resolved_by, exclusion_rule_id FROM ingest_gap WHERE payload ->> 'aptSeq' = ?
                """, Y)).hasSize(3).allSatisfy(row -> assertThat(row)
                .containsEntry("status", "IGNORED")
                .containsEntry("resolved_by", "ADMIN:9")
                .containsEntry("exclusion_rule_id", response.exclusionId()));
        assertThat(status(other)).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForMap("""
                SELECT scope, gap_key, apt_seq, apt_dong, reason, created_by FROM ingest_exclusion_rule WHERE id = ?
                """, response.exclusionId())).containsEntry("scope", "COMPLEX")
                .containsEntry("gap_key", null)
                .containsEntry("apt_seq", Y)
                .containsEntry("apt_dong", "")
                .containsEntry("reason", "오피스텔")
                .containsEntry("created_by", "ADMIN:9");
    }

    @Test
    void 제외_후_다음_수집에서_그_거래는_결손_저장_없이_excluded_count로만_세고_원장_불변식을_지킨다() {
        long apartment = fixtures.apartment(PREFIX + "A", "제외테스트단지");
        fixtures.pendingGap(trade(Y, "101", 9, 1));
        service.create(complex(Y, null), ADMIN);
        // Y 거래 2건(하나는 도로명이 아파트와 맞아도 제외), Z 거래 1건(미매칭 결손)
        AptTradeItem matchable = new AptTradeItem(
                "제외테스트단지", Y, "2026", "9", "15", "100,000", "84.9612", "2", null,
                PREFIX + "A로", "00001", "00000", "11680", "10100", "101", null, "역삼동", null, null
        );

        Collected collected = collect(List.of(trade(Y, "101", 9, 1), matchable, trade(Z, "101", 9, 1)));

        assertThat(collected.result()).isEqualTo(new WriteResult(3, 0, 0, 0, 1, 2));
        assertThat(jdbcTemplate.queryForMap("""
                SELECT fetched_count, matched_count, gap_count, excluded_count FROM transaction_ingest_task WHERE id = ?
                """, collected.taskId())).containsEntry("fetched_count", 3)
                .containsEntry("matched_count", 0)
                .containsEntry("gap_count", 1)
                .containsEntry("excluded_count", 2);
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM ingest_gap WHERE status = 'PENDING' AND payload ->> 'aptSeq' = ?
                """, Y)).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = ?", Y)).isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_source_record WHERE gap_key LIKE ?", Y + "%"))
                .as("제외된 거래의 원문은 보관한다").isEqualTo(2);
        assertThat(apartment).isPositive();
    }

    @Test
    void 개별_거래_제외는_그_결손_키만_빼고_다음_수집에서_결손을_다시_만들지_않는다() {
        long target = fixtures.pendingGap(trade(Y, "101", 9, 1));
        long sibling = fixtures.pendingGap(trade(Y, "101", 9, 2));

        ExclusionCreateResponse response = service.create(transaction(target), ADMIN);
        Collected collected = collect(List.of(trade(Y, "101", 9, 1), trade(Y, "101", 9, 2)));

        assertThat(response.ignoredGaps()).isEqualTo(1);
        assertThat(status(target)).isEqualTo("IGNORED");
        assertThat(status(sibling)).isEqualTo("PENDING");
        assertThat(collected.result()).isEqualTo(new WriteResult(2, 0, 0, 0, 1, 1));
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE gap_key = ? AND status = 'PENDING'",
                gapKey(target))).isZero();
    }

    @Test
    void 동_단위_제외는_그_동만_IGNORED로_바꾼다() {
        fixtures.pendingGap(trade(Y, "101", 9, 1));
        long otherDong = fixtures.pendingGap(trade(Y, "102", 9, 1));

        ExclusionCreateResponse response = service.create(complex(Y, "101"), ADMIN);

        assertThat(response.ignoredGaps()).isEqualTo(1);
        assertThat(status(otherDong)).isEqualTo("PENDING");
    }

    @Test
    void 해제하면_그_규칙으로_IGNORED된_결손이_PENDING으로_돌아오고_즉시_재처리된다() {
        for (int floor = 1; floor <= 3; floor++) {
            fixtures.pendingGap(trade(Y, "101", 9, floor));
        }
        ExclusionCreateResponse created = service.create(complex(Y, null), ADMIN);

        ExclusionDeleteResponse deleted = service.delete(created.exclusionId(), ADMIN);

        assertThat(deleted.status()).isEqualTo("DELETED");
        assertThat(deleted.reopenedGaps()).isEqualTo(3);
        assertThat(deleted.recreatedFromSource()).as("원문이 없는 결손뿐이라 다시 만들 것이 없다").isZero();
        assertThat(deleted.reprocess().status()).isEqualTo(ReprocessSummary.Status.COMPLETED);
        assertThat(deleted.reprocess().targeted()).isEqualTo(3);
        assertThat(deleted.reprocess().stillFailed()).as("연결할 아파트가 없어 다시 미매칭").isEqualTo(3);
        assertThat(jdbcTemplate.queryForList("""
                SELECT status, exclusion_rule_id, retry_count FROM ingest_gap WHERE payload ->> 'aptSeq' = ?
                """, Y)).hasSize(3).allSatisfy(row -> assertThat(row)
                .containsEntry("status", "PENDING")
                .containsEntry("exclusion_rule_id", null)
                .containsEntry("retry_count", 1));
        assertThat(jdbcTemplate.queryForMap(
                "SELECT deleted_at IS NOT NULL AS deleted, deleted_by FROM ingest_exclusion_rule WHERE id = ?",
                created.exclusionId()
        )).containsEntry("deleted", true).containsEntry("deleted_by", "ADMIN:9");
        assertThat(service.delete(created.exclusionId(), ADMIN).status()).isEqualTo("ALREADY_DELETED");
    }

    @Test
    void 해제할_때_같은_키의_PENDING이_이미_있으면_그쪽을_남기고_IGNORED는_그대로다() {
        long ignored = fixtures.pendingGap(trade(Y, "101", 9, 1));
        ExclusionCreateResponse created = service.create(complex(Y, null), ADMIN);
        // 규칙을 거치지 않고 같은 키의 PENDING이 생긴 경우(운영 SQL 등)
        long pending = fixtures.pendingGap(trade(Y, "101", 9, 1));

        ExclusionDeleteResponse deleted = service.delete(created.exclusionId(), ADMIN);

        assertThat(deleted.reopenedGaps()).isZero();
        assertThat(deleted.reprocess().status()).isEqualTo(ReprocessSummary.Status.NOT_RUN);
        assertThat(status(ignored)).isEqualTo("IGNORED");
        assertThat(status(pending)).isEqualTo("PENDING");
    }

    @Test
    void 해제하면_규칙이_살아_있는_동안_제외로만_센_거래를_원문에서_PENDING_결손으로_만들고_즉시_재처리한다() {
        long apartment = fixtures.apartment(PREFIX + "A", "제외테스트단지");
        ExclusionCreateResponse created = service.create(complex(Y, null), ADMIN);
        service.create(complex(Y, "103"), ADMIN);
        // 해제 뒤 104동은 수동 규칙으로 A에 붙는다(제외는 매칭보다 먼저라 규칙이 있어도 수집 때는 제외됐다).
        jdbcTemplate.update("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, created_by) VALUES (?, '104', ?, 9)
                """, Y, apartment);
        AptTradeItem unmatched = trade(Y, "101", 9, 1);
        AptTradeItem alreadyPending = trade(Y, "101", 9, 2);
        AptTradeItem byRule = trade(Y, "104", 9, 1);
        AptTradeItem stored = trade(Y, "102", 9, 1);
        AptTradeItem otherExclusion = trade(Y, "103", 9, 1);
        Collected collected = collect(List.of(unmatched, alreadyPending, byRule, stored, otherExclusion, trade(Z, "101", 9, 1)));
        assertThat(collected.result()).as("Y 5건은 결손 없이 제외로만 센다").isEqualTo(new WriteResult(6, 0, 0, 0, 1, 5));
        long pending = fixtures.pendingGap(alreadyPending);
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, exclusive_area, price, floor, dedup_key, apt_seq, apt_dong,
                    match_method, matcher_version
                ) VALUES (?, DATE '2026-09-15', 84.96, 100000, 1, ?, ?, '102', 'ROAD_ADDRESS', 'match-v2')
                """, apartment, dedupKey(stored), Y);

        ExclusionDeleteResponse deleted = service.delete(created.exclusionId(), ADMIN);

        assertThat(deleted.reopenedGaps()).isZero();
        assertThat(deleted.recreatedFromSource()).as("미매칭 1건 + 규칙으로 붙을 1건").isEqualTo(2);
        assertThat(deleted.reprocess().status()).isEqualTo(ReprocessSummary.Status.COMPLETED);
        assertThat(deleted.reprocess().targeted()).isEqualTo(2);
        assertThat(deleted.reprocess().resolved()).isEqualTo(1);
        assertThat(deleted.reprocess().stillFailed()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForMap("""
                SELECT apartment_id, match_method FROM apartment_transaction WHERE dedup_key = ?
                """, dedupKey(byRule))).containsEntry("apartment_id", apartment).containsEntry("match_method", "MANUAL_RULE");
        assertThat(jdbcTemplate.queryForMap("""
                SELECT status, reason_code, retry_count, task_type, resolved_by FROM ingest_gap WHERE gap_key = ?
                """, dedupKey(unmatched))).containsEntry("status", "PENDING")
                .containsEntry("reason_code", "APARTMENT_NOT_FOUND")
                .containsEntry("retry_count", 1)
                .containsEntry("task_type", null);
        assertThat(jdbcTemplate.queryForMap("SELECT status, resolved_by FROM ingest_gap WHERE gap_key = ?", dedupKey(byRule)))
                .containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:9");
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE gap_key = ?", dedupKey(alreadyPending)))
                .as("이미 PENDING인 키는 다시 만들지 않는다").isEqualTo(1);
        assertThat(status(pending)).isEqualTo("PENDING");
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE gap_key = ?", dedupKey(stored)))
                .as("이미 저장된 키는 만들지 않는다").isZero();
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE gap_key = ?", dedupKey(otherExclusion)))
                .as("다른 살아 있는 제외 규칙에 걸리는 키는 만들지 않는다").isZero();
        assertThat(fixtures.count("""
                SELECT COUNT(*) FROM ingest_gap WHERE status = 'PENDING' AND payload ->> 'aptSeq' = ?
                """, Z)).as("범위 밖 결손은 그대로").isEqualTo(1);
    }

    @Test
    void 해제할_때_원문이_여러_번_관측돼도_gap_key별_최신_1건으로_한_번만_만들고_되돌린_결손과_겹치지_않는다() {
        long ignored = fixtures.pendingGap(trade(Y, "101", 9, 1));
        ExclusionCreateResponse created = service.create(transaction(ignored), ADMIN);
        collect(List.of(trade(Y, "101", 9, 1)));
        collect(List.of(trade(Y, "101", 9, 1)));
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_source_record WHERE gap_key = ?", gapKey(ignored)))
                .isEqualTo(1);

        ExclusionDeleteResponse deleted = service.delete(created.exclusionId(), ADMIN);

        assertThat(deleted.reopenedGaps()).isEqualTo(1);
        assertThat(deleted.recreatedFromSource()).as("되돌린 결손이 같은 키를 이미 PENDING으로 갖고 있다").isZero();
        assertThat(deleted.reprocess().targeted()).isEqualTo(1);
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_gap WHERE gap_key = ? AND status = 'PENDING'",
                gapKey(ignored))).isEqualTo(1);
    }

    @Test
    void 범위_안에_저장된_거래가_있으면_409이고_아무것도_바꾸지_않는다() {
        long apartment = fixtures.apartment(PREFIX + "A", "제외테스트단지");
        fixtures.storedTransaction(Y, "101", 3, apartment);
        long gap = fixtures.pendingGap(trade(Y, "101", 9, 1));

        Throwable thrown = catchThrowable(() -> service.create(complex(Y, null), ADMIN));

        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception -> {
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED);
            assertThat(exception.getData()).containsEntry("existingTransactions", 1);
        });
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_exclusion_rule")).isZero();
        assertThat(status(gap)).isEqualTo("PENDING");
    }

    @Test
    void 같은_대상을_다시_만들면_기존_규칙을_돌려준다() {
        fixtures.pendingGap(trade(Y, "101", 9, 1));

        ExclusionCreateResponse first = service.create(complex(Y, null), ADMIN);
        ExclusionCreateResponse second = service.create(complex(Y, ""), ADMIN);

        assertThat(second.created()).isFalse();
        assertThat(second.exclusionId()).isEqualTo(first.exclusionId());
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_exclusion_rule")).isEqualTo(1);
        assertThat(service.getExclusions(false)).singleElement().satisfies(item -> {
            assertThat(item.scope()).isEqualTo("COMPLEX");
            assertThat(item.ignoredGaps()).isEqualTo(1);
        });
    }

    @Test
    void 재처리는_매칭_전에_제외_규칙을_보고_범위_안_PENDING_결손을_IGNORED로_닫는다() {
        service.create(complex(Y, null), ADMIN);
        long reappeared = fixtures.pendingGap(trade(Y, "101", 9, 5));
        TransactionGapReprocessor reprocessor = new TransactionGapReprocessor(
                new IngestGapRepository(jdbcTemplate),
                new TransactionUpsertRepository(jdbcTemplate),
                new ApartmentMatchSnapshotLoader(jdbcTemplate),
                new IngestExclusionRuleRepository(jdbcTemplate),
                fixtures.transactionManager()
        );

        ReprocessResult result = reprocessor.reprocess(ReprocessScope.byAptSeq(Y), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(1, 0, 0, 0, 0, 1));
        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, resolved_by, exclusion_rule_id IS NOT NULL AS linked FROM ingest_gap WHERE id = ?",
                reappeared
        )).containsEntry("status", "IGNORED").containsEntry("resolved_by", "BATCH").containsEntry("linked", true);
    }

    @Test
    void 없는_결손_id는_404이고_적재_실행_중이면_409다() {
        assertThat(catchThrowable(() -> service.create(transaction(987_654_321L), ADMIN)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INGEST_GAP_NOT_FOUND));

        fixtures.pendingGap(trade(Y, "101", 9, 1));
        AdminExclusionService blocked = fixtures.exclusionService(runningExplorer());
        assertThat(catchThrowable(() -> blocked.create(complex(Y, null), ADMIN)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING));
        assertThat(fixtures.count("SELECT COUNT(*) FROM ingest_exclusion_rule")).isZero();
        assertThat(catchThrowable(() -> service.delete(987_654_321L, ADMIN)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXCLUSION_NOT_FOUND));
    }

    @Test
    void 목록은_해제한_규칙을_기본으로_빼고_includeDeleted면_포함한다() {
        ExclusionCreateResponse created = service.create(complex(Y, null), ADMIN);
        service.create(complex(Z, "101"), ADMIN);
        service.delete(created.exclusionId(), ADMIN);

        List<ExclusionItem> active = service.getExclusions(false);
        List<ExclusionItem> all = service.getExclusions(true);

        assertThat(active).extracting(ExclusionItem::aptSeq).containsExactly(Z);
        assertThat(all).hasSize(2);
        assertThat(all).filteredOn(item -> item.id() == created.exclusionId()).singleElement()
                .satisfies(item -> assertThat(item.deletedBy()).isEqualTo("ADMIN:9"));
    }

    // ---------------------------------------------------------------------

    private Collected collect(List<AptTradeItem> trades) {
        long taskId = jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES (?, '11680', '202609', 'RUNNING')
                RETURNING id
                """, Long.class, "20261023_%03d".formatted(RUN_SEQUENCE.incrementAndGet()));
        TransactionSyncProcessor processor = new TransactionSyncProcessor(
                new ApartmentMatcher(new ApartmentMatchSnapshotLoader(jdbcTemplate).load()),
                new IngestExclusionRuleRepository(jdbcTemplate).loadSnapshot()
        );
        List<TransactionSyncItem> items = trades.stream().map(trade -> processor.process(TradeReadItem.of(trade))).toList();
        TransactionSyncWriter writer = new TransactionSyncWriter(
                jdbcTemplate,
                new IngestGapRepository(jdbcTemplate),
                new IngestTaskLedgerRepository(jdbcTemplate),
                new ObjectMapper()
        );
        WriteResult result = transactionTemplate.execute(status -> writer.write(taskId, items));
        return new Collected(taskId, result);
    }

    private static ExclusionCreateRequest complex(String aptSeq, String aptDong) {
        return new ExclusionCreateRequest("COMPLEX", null, aptSeq, aptDong, "오피스텔");
    }

    private static ExclusionCreateRequest transaction(long gapId) {
        return new ExclusionCreateRequest("TRANSACTION", gapId, null, null, "신고 오류");
    }

    private String status(long gapId) {
        return jdbcTemplate.queryForObject("SELECT status FROM ingest_gap WHERE id = ?", String.class, gapId);
    }

    private static String dedupKey(AptTradeItem item) {
        return ((TradeNormalizer.Normalized) TradeNormalizer.normalize(item)).dedupKey();
    }

    private String gapKey(long gapId) {
        return jdbcTemplate.queryForObject("SELECT gap_key FROM ingest_gap WHERE id = ?", String.class, gapId);
    }

    private record Collected(long taskId, WriteResult result) {
    }
}
