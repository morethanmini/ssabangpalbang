package com.ssafy.ssabangpalbang.batch.matching;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.batch.gap.TradePayloadReader;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleDeletionService.RuleDeletionResult;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 수동 매칭 규칙 삭제(2026-10-21 사용자 결정 D2)를 실제 PostgreSQL(Flyway V40까지)에서 검증한다: 소프트 삭제, 그 규칙으로
 * 붙어 있던 실거래만 떼어내 PENDING 결손으로 기록, 결손 payload를 160 계약 형식으로 다시 만들어 재처리(161)가 올바른 규칙으로
 * 다시 저장할 수 있는지, 한 트랜잭션 원자성, 삭제자 형식 검증. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class ApartmentMatchRuleDeletionServicePostgresTest {

    private static final String X = "T207-X";
    private static final String Y = "T207-Y";
    private static final String ADMIN = "ADMIN:7";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbcTemplate;
    private static TransactionTemplate transactionTemplate;
    private static ApartmentMatchRuleDeletionService service;

    private long apartmentA;
    private long apartmentB;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        service = new ApartmentMatchRuleDeletionService(
                new ApartmentMatchRuleRepository(jdbcTemplate),
                new TransactionUpsertRepository(jdbcTemplate),
                new IngestGapRepository(jdbcTemplate),
                new ObjectMapper()
        );
    }

    @BeforeEach
    void setUp() {
        apartmentA = apartment("T207-A", "이백칠가단지", "서울특별시 강남구 이백칠로 1");
        apartmentB = apartment("T207-B", "이백칠나단지", "서울특별시 강남구 이백칠로 2");
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T207-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T207-%'");
    }

    @Test
    void 규칙을_지우면_소프트_삭제하고_그_규칙으로_붙은_거래만_떼어내_PENDING_결손으로_남긴다() {
        long ruleX = rule(X, "", apartmentA);
        rule(Y, "", apartmentA);
        AptTradeItem dong101 = trade(X, "101", "12", null, null);
        AptTradeItem canceledNoDong = trade(X, "", "3", "O", "26.09.20");
        AptTradeItem otherRule = trade(Y, "101", "12", null, null);
        AptTradeItem byRoad = trade(X, "101", "20", null, null);
        store(dong101, apartmentA, MatchMethod.MANUAL_RULE);
        store(canceledNoDong, apartmentA, MatchMethod.MANUAL_RULE);
        store(otherRule, apartmentA, MatchMethod.MANUAL_RULE);
        store(byRoad, apartmentA, MatchMethod.ROAD_ADDRESS);

        RuleDeletionResult result = delete(ruleX);

        assertThat(result).isEqualTo(new RuleDeletionResult(RuleDeletionResult.Status.DELETED, ruleX, 2));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM apartment_match_rule WHERE id = ?", Boolean.class, ruleX
        )).isTrue();
        assertThat(storedKeys()).as("다른 규칙·자동 매칭으로 붙은 거래는 그대로")
                .containsExactlyInAnyOrder(dedupKey(otherRule), dedupKey(byRoad));
        List<Map<String, Object>> gaps = jdbcTemplate.queryForList("""
                SELECT gap_key, data_type, task_type, task_id, status, reason_code, reason_detail, matcher_version,
                       payload::text AS payload
                FROM ingest_gap ORDER BY gap_key
                """);
        assertThat(gaps).extracting(gap -> gap.get("gap_key"))
                .containsExactlyInAnyOrder(dedupKey(dong101), dedupKey(canceledNoDong));
        assertThat(gaps).allSatisfy(gap -> {
            assertThat(gap).containsEntry("data_type", "TRANSACTION")
                    .containsEntry("status", "PENDING")
                    .containsEntry("reason_code", "APARTMENT_NOT_FOUND")
                    .containsEntry("task_type", null)
                    .containsEntry("task_id", null)
                    .containsEntry("matcher_version", null);
            assertThat((String) gap.get("reason_detail")).contains("ruleId=" + ruleX, ADMIN);
            // 재처리가 다시 읽을 수 있는 160 payload 계약 형식이고, 같은 dedup_key가 다시 계산된다.
            AptTradeItem reread = TradePayloadReader.read((String) gap.get("payload"));
            assertThat(dedupKey(reread)).isEqualTo(gap.get("gap_key"));
            assertThat(reread.sigunguCode()).isEqualTo("11680");
            assertThat(reread.legalDongCode()).isEqualTo("10100");
            assertThat(reread.aptName()).as("원문에 없던 값은 넣지 않는다").isNull();
            assertThat(reread.roadName()).isNull();
        });
        AptTradeItem canceledReread = TradePayloadReader.read((String) gaps.stream()
                .filter(gap -> gap.get("gap_key").equals(dedupKey(canceledNoDong)))
                .findFirst().orElseThrow().get("payload"));
        TradeNormalizer.Normalized normalized = (TradeNormalizer.Normalized) TradeNormalizer.normalize(canceledReread);
        assertThat(normalized.canceled()).isTrue();
        assertThat(normalized.canceledDate()).isEqualTo(LocalDate.of(2026, 9, 20));
        assertThat(normalized.price()).isEqualTo(285_000L);
    }

    @Test
    void 떼어낸_거래는_재처리에서_규칙이_없으면_PENDING이고_올바른_규칙이_생기면_같은_키로_다시_저장된다() {
        long ruleX = rule(X, "", apartmentA);
        AptTradeItem trade = trade(X, "101", "12", "O", "26.09.20");
        store(trade, apartmentA, MatchMethod.MANUAL_RULE);
        Map<String, Object> before = jdbcTemplate.queryForMap("""
                SELECT deal_date, exclusive_area, price, floor, is_canceled, canceled_date, apt_seq, apt_dong
                FROM apartment_transaction WHERE dedup_key = ?
                """, dedupKey(trade));
        delete(ruleX);

        ReprocessResult withoutRule = reprocessor().reprocess(ReprocessScope.all(), "BATCH");

        assertThat(withoutRule).isEqualTo(new ReprocessResult(1, 0, 1, 0, 0));
        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, reason_code, retry_count FROM ingest_gap WHERE gap_key = ?", dedupKey(trade)
        )).containsEntry("status", "PENDING").containsEntry("reason_code", "APARTMENT_NOT_FOUND")
                .containsEntry("retry_count", 1);

        rule(X, "", apartmentB);
        ReprocessResult withRule = reprocessor().reprocess(ReprocessScope.byAptSeq(X), "ADMIN:7");

        assertThat(withRule).isEqualTo(new ReprocessResult(1, 1, 0, 0, 0));
        Map<String, Object> after = jdbcTemplate.queryForMap("""
                SELECT apartment_id, match_method, deal_date, exclusive_area, price, floor, is_canceled, canceled_date,
                       apt_seq, apt_dong
                FROM apartment_transaction WHERE dedup_key = ?
                """, dedupKey(trade));
        assertThat(after).containsEntry("apartment_id", apartmentB).containsEntry("match_method", "MANUAL_RULE");
        after.remove("apartment_id");
        after.remove("match_method");
        assertThat(after).as("저장돼 있던 값이 그대로 돌아온다").isEqualTo(before);
        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, resolved_by FROM ingest_gap WHERE gap_key = ?", dedupKey(trade)
        )).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:7");
    }

    @Test
    void 지운_규칙과_같은_아파트로_규칙을_다시_만들면_재처리에서_다시_붙는다() {
        long ruleX = rule(X, "", apartmentA);
        AptTradeItem trade = trade(X, "101", "12", null, null);
        store(trade, apartmentA, MatchMethod.MANUAL_RULE);
        delete(ruleX);

        rule(X, "", apartmentA);
        ReprocessResult result = reprocessor().reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result.resolved()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT apartment_id FROM apartment_transaction WHERE dedup_key = ?", Long.class, dedupKey(trade)
        )).isEqualTo(apartmentA);
    }

    @Test
    void 단지_전체_규칙을_지워도_살아_있는_동_규칙으로_붙은_거래는_남는다() {
        rule(X, "101", apartmentA);
        long complexRule = rule(X, "", apartmentA);
        AptTradeItem dong101 = trade(X, "101", "12", null, null);
        AptTradeItem dong102 = trade(X, "102", "12", null, null);
        store(dong101, apartmentA, MatchMethod.MANUAL_RULE);
        store(dong102, apartmentA, MatchMethod.MANUAL_RULE);

        RuleDeletionResult result = delete(complexRule);

        assertThat(result.detachedTransactions()).isEqualTo(1);
        assertThat(storedKeys()).containsExactly(dedupKey(dong101));
    }

    @Test
    void 동_규칙을_지우면_그_동의_거래만_떼어낸다() {
        long dongRule = rule(X, "101", apartmentA);
        rule(X, "", apartmentB);
        AptTradeItem dong101 = trade(X, "101", "12", null, null);
        AptTradeItem dong102 = trade(X, "102", "12", null, null);
        store(dong101, apartmentA, MatchMethod.MANUAL_RULE);
        store(dong102, apartmentB, MatchMethod.MANUAL_RULE);

        RuleDeletionResult result = delete(dongRule);

        assertThat(result.detachedTransactions()).isEqualTo(1);
        assertThat(storedKeys()).containsExactly(dedupKey(dong102));
    }

    @Test
    void 결손_기록이_실패하면_규칙_삭제와_거래_떼어내기도_롤백된다() {
        long ruleX = rule(X, "", apartmentA);
        AptTradeItem trade = trade(X, "101", "12", null, null);
        store(trade, apartmentA, MatchMethod.MANUAL_RULE);
        jdbcTemplate.execute("""
                ALTER TABLE ingest_gap
                    ADD CONSTRAINT ck_test_207_gap_fail CHECK (gap_key NOT LIKE 'T207-%') NOT VALID
                """);
        try {
            assertThatThrownBy(() -> delete(ruleX)).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.execute("ALTER TABLE ingest_gap DROP CONSTRAINT ck_test_207_gap_fail");
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NULL FROM apartment_match_rule WHERE id = ?", Boolean.class, ruleX
        )).as("규칙 삭제 롤백").isTrue();
        assertThat(storedKeys()).as("거래 떼어내기 롤백").containsExactly(dedupKey(trade));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class)).isZero();
    }

    @Test
    void 삭제자가_ADMIN_형식이_아니면_IllegalArgumentException이고_아무것도_바꾸지_않는다() {
        long ruleX = rule(X, "", apartmentA);
        store(trade(X, "101", "12", null, null), apartmentA, MatchMethod.MANUAL_RULE);

        for (String deletedBy : new String[]{null, "BATCH", "admin:7", "ADMIN:", "ADMIN:7 "}) {
            assertThatThrownBy(() -> delete(ruleX, deletedBy)).isInstanceOf(IllegalArgumentException.class);
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NULL FROM apartment_match_rule WHERE id = ?", Boolean.class, ruleX
        )).isTrue();
        assertThat(storedKeys()).hasSize(1);
    }

    @Test
    void 없는_규칙은_NOT_FOUND_이미_지운_규칙은_ALREADY_DELETED이고_아무것도_바꾸지_않는다() {
        long ruleX = rule(X, "", apartmentA);
        delete(ruleX);
        AptTradeItem later = trade(X, "101", "30", null, null);
        store(later, apartmentA, MatchMethod.MANUAL_RULE);

        assertThat(delete(ruleX).status()).isEqualTo(RuleDeletionResult.Status.ALREADY_DELETED);
        assertThat(delete(9_999_999L).status()).isEqualTo(RuleDeletionResult.Status.NOT_FOUND);
        assertThat(storedKeys()).containsExactly(dedupKey(later));
    }

    private RuleDeletionResult delete(long ruleId) {
        return delete(ruleId, ADMIN);
    }

    private RuleDeletionResult delete(long ruleId, String deletedBy) {
        return transactionTemplate.execute(status -> service.delete(ruleId, deletedBy));
    }

    private static TransactionGapReprocessor reprocessor() {
        return new TransactionGapReprocessor(
                new IngestGapRepository(jdbcTemplate),
                new TransactionUpsertRepository(jdbcTemplate),
                new ApartmentMatchSnapshotLoader(jdbcTemplate),
                new DataSourceTransactionManager(dataSource)
        );
    }

    /** 수집 Writer와 같은 정규화·UPSERT로 저장한다. */
    private void store(AptTradeItem item, long apartmentId, MatchMethod method) {
        TradeNormalizer.Normalized normalized = (TradeNormalizer.Normalized) TradeNormalizer.normalize(item);
        new TransactionUpsertRepository(jdbcTemplate).upsert(List.of(new TransactionSyncItem.Upsert(
                normalized.toRow(apartmentId, method, ApartmentMatcher.MATCHER_VERSION), normalized.dedupKey()
        )));
    }

    private List<String> storedKeys() {
        return jdbcTemplate.queryForList(
                "SELECT dedup_key FROM apartment_transaction WHERE apt_seq LIKE 'T207-%' ORDER BY dedup_key", String.class
        );
    }

    private long rule(String aptSeq, String aptDong, long apartmentId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, ?, ?) RETURNING id",
                Long.class, aptSeq, aptDong, apartmentId
        );
    }

    private long apartment(String complexCode, String name, String address) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude
                ) VALUES (?, ?, ?, '11680', '역삼동', '1168010100', 127.03, 37.50)
                RETURNING id
                """, Long.class, complexCode, name, address);
    }

    /** 어느 아파트와도 도로명·단지명이 맞지 않는 거래(수동 규칙으로만 붙는다). */
    private static AptTradeItem trade(String aptSeq, String aptDong, String floor, String cdealType, String cdealDay) {
        return new AptTradeItem(
                "이백칠미등록", aptSeq, "2026", "9", "15", "285,000", "84.9612", floor, cdealType,
                "이백칠없는길", "00009", "00000", "11680", "10100", aptDong, cdealDay, "역삼동"
        );
    }

    private static String dedupKey(AptTradeItem item) {
        return ((TradeNormalizer.Normalized) TradeNormalizer.normalize(item)).dedupKey();
    }
}
