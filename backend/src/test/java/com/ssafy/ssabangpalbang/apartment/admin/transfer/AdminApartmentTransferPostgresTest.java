package com.ssafy.ssabangpalbang.apartment.admin.transfer;

import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.request.ApartmentTransferRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.TransferWarning;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 2026-10-26 결정 D1 재현 테스트(실제 PostgreSQL, Flyway 전체, TransactionSyncJob): 수동 단지 M에 저장된 거래가 있을 때 M을 다른
 * 아파트 T로 삭제·이관하고 같은 월을 다시 수집해도 거래 행 수와 연결 아파트(T, 수동 규칙)가 유지된다. 이관 없이 M을 병합으로 지웠다면
 * 다음 수집이 매칭에 실패해 거래를 떼어냈을 경우다(D2). 수동 단지를 가리키던 규칙이 있으면 RULE_UPDATE로 바꾼다. 수동 단지를 가리키던
 * 지운 규칙은 대상으로 옮기지 않고 지운다(round1 N1).
 * 실거래 API 클라이언트는 mock이고 값은 모두 가짜다.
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
class AdminApartmentTransferPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String GANGNAM = "11680";
    private static final String YEOKSAM = "1168010100";
    private static final String DEAL_YM = "202609";
    private static final String NAME_SEQ = "T223T-1";
    private static final String RULE_SEQ = "T223T-2";
    private static final String ROAD_SEQ = "T223T-3";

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
    private ApartmentTransferService transferService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AptTradeClient tradeClient;

    private long target;
    private long manual;

    @BeforeEach
    void setUp() {
        when(tradeClient.fetch(anyString(), anyString())).thenReturn(new TradeFetchResult(List.of(), 0, 1));
        target = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code, longitude, latitude
                ) VALUES ('T223T-K1', '이관대상단지', '서울특별시 강남구 이관대상로 1', ?, '강남구', '역삼동', ?, 127.03, 37.50)
                RETURNING id
                """, Long.class, GANGNAM, YEOKSAM);
        manual = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code, longitude, latitude,
                    source, source_note
                ) VALUES (?, '수동이관단지', '서울 강남구 수동이관로 7', ?, '강남구', '역삼동', ?, 127.03, 37.50,
                          'MANUAL', '구청 자료')
                RETURNING id
                """, Long.class, "MANUAL-" + UUID.randomUUID(), GANGNAM, YEOKSAM);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM apartment_transfer_history");
        jdbcTemplate.update("DELETE FROM transaction_relink_item");
        jdbcTemplate.update("DELETE FROM transaction_relink_history");
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_source_record");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        String fixtures = "SELECT id FROM apartment WHERE complex_code LIKE 'T223T-%' OR complex_code LIKE 'MANUAL-%'";
        jdbcTemplate.update("DELETE FROM apartment_favorite WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T223T-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T223T-%' OR complex_code LIKE 'MANUAL-%'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 't223t-%'");
    }

    @Test
    void 이름으로_저장된_수동_단지_거래는_이관_뒤_같은_월을_다시_수집해도_행_수와_연결_아파트가_유지된다() throws Exception {
        List<AptTradeItem> trades = List.of(trade(NAME_SEQ, 3), trade(NAME_SEQ, 4), trade(NAME_SEQ, 5));
        givenTrades(trades);
        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactions(NAME_SEQ)).hasSize(3).extracting("apartment_id", "match_method")
                .containsOnly(tuple(manual, "NAME"));
        long member = jdbcTemplate.queryForObject(
                "INSERT INTO member (email, nickname) VALUES ('t223t-1@test.local', 't223t-1') RETURNING id", Long.class
        );
        jdbcTemplate.update("INSERT INTO apartment_favorite (member_id, apartment_id) VALUES (?, ?)", member, manual);

        ApartmentTransferPreviewResponse preview = transferService.preview(manual, request());

        assertThat(preview.transactionCount()).isEqualTo(3);
        assertThat(preview.transactionsByAptSeq())
                .extracting(ApartmentTransferPreviewResponse.AptSeqTransactionCount::aptSeq,
                        ApartmentTransferPreviewResponse.AptSeqTransactionCount::count)
                .containsExactly(tuple(NAME_SEQ, 3));
        assertThat(preview.relinks()).singleElement().satisfies(step -> {
            assertThat(step.aptSeq()).isEqualTo(NAME_SEQ);
            assertThat(step.aptDong()).isEmpty();
            assertThat(step.operation()).isEqualTo("RULE_APPLY");
            assertThat(step.ruleId()).isNull();
            assertThat(step.changes()).singleElement().satisfies(change -> {
                assertThat(change.fromApartmentId()).isEqualTo(manual);
                assertThat(change.toApartmentId()).isEqualTo(target);
                assertThat(change.count()).isEqualTo(3);
            });
        });
        assertThat(preview.moves()).containsEntry("apartment_transaction", 0).containsEntry("apartment_favorite", 1);
        assertThat(count("SELECT COUNT(*) FROM apartment_match_rule")).as("미리보기는 바꾸지 않는다").isZero();

        ApartmentTransferResponse response = transferService.transfer(manual, request(), 9L);

        assertThat(response.status()).isEqualTo(ApartmentTransferResponse.SUCCEEDED);
        assertThat(response.transferHistoryId()).isNotNull();
        assertThat(response.relinks()).singleElement().satisfies(relink -> {
            assertThat(relink.operation()).isEqualTo("RULE_APPLY");
            assertThat(relink.status()).isEqualTo("SUCCEEDED");
        });
        assertThat(response.moves()).containsEntry("apartment_favorite", 1).containsEntry("apartment_transaction", 0);
        assertThat(count("SELECT COUNT(*) FROM apartment WHERE id = ?", manual)).isZero();
        assertThat(transactions(NAME_SEQ)).hasSize(3).extracting("apartment_id", "match_method")
                .containsOnly(tuple(target, "MANUAL_RULE"));
        assertThat(jdbcTemplate.queryForList(
                "SELECT apt_dong, apartment_id FROM apartment_match_rule WHERE apt_seq = ? AND deleted_at IS NULL", NAME_SEQ
        )).singleElement().satisfies(rule -> assertThat(rule).containsEntry("apt_dong", "").containsEntry("apartment_id", target));
        assertThat(jdbcTemplate.queryForObject("SELECT apartment_id FROM apartment_favorite WHERE member_id = ?", Long.class,
                member)).isEqualTo(target);
        Map<String, Object> history = jdbcTemplate.queryForMap("SELECT * FROM apartment_transfer_history");
        assertThat(history).containsEntry("manual_apartment_id", manual)
                .containsEntry("target_apartment_id", target)
                .containsEntry("transferred_by", 9L);
        assertThat(count("SELECT COUNT(*) FROM transaction_relink_history WHERE status = 'SUCCEEDED'")).isEqualTo(1);

        // 같은 월 재수집: 수동 단지가 없어도 규칙이 거래를 대상 아파트에 붙인다(행 삭제·결손 없음).
        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);

        assertThat(transactions(NAME_SEQ)).hasSize(3).extracting("apartment_id", "match_method")
                .containsOnly(tuple(target, "MANUAL_RULE"));
        assertThat(count("SELECT COUNT(*) FROM ingest_gap WHERE status = 'PENDING'")).isZero();
    }

    @Test
    void 수동_단지를_가리키던_규칙은_RULE_UPDATE로_대상에_옮기고_재수집해도_유지된다() throws Exception {
        long ruleId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, '', ?) RETURNING id
                """, Long.class, RULE_SEQ, manual);
        List<AptTradeItem> trades = List.of(trade(RULE_SEQ, 6), trade(RULE_SEQ, 7));
        givenTrades(trades);
        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactions(RULE_SEQ)).hasSize(2).extracting("apartment_id", "match_method")
                .containsOnly(tuple(manual, "MANUAL_RULE"));

        ApartmentTransferPreviewResponse preview = transferService.preview(manual, request());
        ApartmentTransferResponse response = transferService.transfer(manual, request(), null);

        assertThat(preview.relinks()).singleElement().satisfies(step -> {
            assertThat(step.operation()).isEqualTo("RULE_UPDATE");
            assertThat(step.ruleId()).isEqualTo(ruleId);
        });
        assertThat(response.status()).isEqualTo(ApartmentTransferResponse.SUCCEEDED);
        assertThat(transactions(RULE_SEQ)).hasSize(2).extracting("apartment_id", "match_method")
                .containsOnly(tuple(target, "MANUAL_RULE"));
        assertThat(jdbcTemplate.queryForList(
                "SELECT apartment_id FROM apartment_match_rule WHERE apt_seq = ? AND deleted_at IS NULL", Long.class, RULE_SEQ
        )).containsExactly(target);
        assertThat(count("SELECT COUNT(*) FROM apartment_match_rule WHERE apartment_id = ?", manual))
                .as("수동 단지를 가리키는 규칙이 남지 않아 수동 단지를 지울 수 있다").isZero();
        assertThat(count("SELECT COUNT(*) FROM apartment_match_rule WHERE apt_seq = ? AND deleted_at IS NOT NULL", RULE_SEQ))
                .as("RULE_UPDATE가 남긴 옛 규칙(지운 규칙)은 대상으로 옮기지 않고 지운다(round1 N1)").isZero();
        assertThat(response.deletions()).containsEntry("apartment_match_rule", 1);

        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);

        assertThat(transactions(RULE_SEQ)).hasSize(2).extracting("apartment_id", "match_method")
                .containsOnly(tuple(target, "MANUAL_RULE"));
    }

    /**
     * round1 N1 재현: 수동 단지 M을 가리키는 지운 규칙 (Z, '', M)이 있고, 대상 T에 도로명으로 매칭된 Z 거래가 있다. M → T 이관 뒤 같은 월을
     * 다시 수집해도 T의 Z 거래가 그대로 남고 결손이 생기지 않는다. 지운 규칙을 T로 옮겼다면 매처가 Z 거래의 T 자동 매칭을 막아
     * 다음 수집이 T의 거래를 떼어냈을 경우다(D2). 지운 규칙 행은 지워지고 이관 이력에 남는다.
     */
    @Test
    void 수동_단지를_가리키던_지운_규칙은_대상으로_옮기지_않고_지워_재수집에서_대상의_도로명_거래가_유지된다() throws Exception {
        long discardedRuleId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, deleted_at)
                VALUES (?, '', ?, TIMESTAMPTZ '2026-10-01 09:00:00+09')
                RETURNING id
                """, Long.class, ROAD_SEQ, manual);
        List<AptTradeItem> trades = List.of(roadTrade(ROAD_SEQ, 3), roadTrade(ROAD_SEQ, 4));
        givenTrades(trades);
        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(transactions(ROAD_SEQ)).hasSize(2).extracting("apartment_id", "match_method")
                .containsOnly(tuple(target, "ROAD_ADDRESS"));

        ApartmentTransferPreviewResponse preview = transferService.preview(manual, request());

        assertThat(preview.relinks()).as("수동 단지에 저장 거래가 없어 규칙·재연결 단계가 없다").isEmpty();
        assertThat(preview.moves()).containsEntry("apartment_match_rule", 0);
        assertThat(preview.deletions()).containsEntry("apartment_match_rule", 1);
        assertThat(preview.warnings()).extracting(TransferWarning::code)
                .contains(TransferWarning.DELETED_MATCH_RULES_DISCARDED)
                .doesNotContain("DELETED_MATCH_RULE_MOVED");

        ApartmentTransferResponse response = transferService.transfer(manual, request(), 9L);

        assertThat(response.status()).isEqualTo(ApartmentTransferResponse.SUCCEEDED);
        assertThat(response.moves()).containsEntry("apartment_match_rule", 0);
        assertThat(response.deletions()).containsEntry("apartment_match_rule", 1);
        assertThat(count("SELECT COUNT(*) FROM apartment WHERE id = ?", manual)).isZero();
        assertThat(count("SELECT COUNT(*) FROM apartment_match_rule WHERE id = ?", discardedRuleId))
                .as("지운 규칙 행은 대상으로 옮기지 않고 지운다").isZero();
        assertThat(count("SELECT COUNT(*) FROM apartment_match_rule WHERE apt_seq = ?", ROAD_SEQ)).isZero();
        Map<String, Object> history = jdbcTemplate.queryForMap("""
                SELECT manual_snapshot -> 'discardedMatchRules' -> 0 ->> 'id' AS rule_id,
                       manual_snapshot -> 'discardedMatchRules' -> 0 ->> 'aptSeq' AS apt_seq,
                       manual_snapshot -> 'discardedMatchRules' -> 0 ->> 'aptDong' AS apt_dong,
                       manual_snapshot -> 'discardedMatchRules' -> 0 ->> 'deletedAt' AS deleted_at,
                       jsonb_array_length(manual_snapshot -> 'discardedMatchRules') AS discarded,
                       (deleted_counts ->> 'apartment_match_rule')::int AS deleted_rules
                FROM apartment_transfer_history
                WHERE id = ?
                """, response.transferHistoryId());
        assertThat(history)
                .containsEntry("rule_id", Long.toString(discardedRuleId))
                .containsEntry("apt_seq", ROAD_SEQ)
                .containsEntry("apt_dong", "")
                .containsEntry("deleted_at", "2026-10-01T00:00:00Z")
                .containsEntry("discarded", 1)
                .containsEntry("deleted_rules", 1);

        // 같은 월 재수집: T를 막는 지운 규칙이 없어 Z 거래가 도로명으로 T에 그대로 붙는다(행 삭제·결손 없음).
        assertThat(run().getStatus()).isEqualTo(BatchStatus.COMPLETED);

        assertThat(transactions(ROAD_SEQ)).hasSize(2).extracting("apartment_id", "match_method")
                .containsOnly(tuple(target, "ROAD_ADDRESS"));
        assertThat(count("SELECT COUNT(*) FROM ingest_gap WHERE status = 'PENDING'")).isZero();
    }

    private ApartmentTransferRequest request() {
        return new ApartmentTransferRequest(target, "K-apt 단지로 정리");
    }

    /** 역삼동 실거래(도로명 없음, 단지명 = 수동 단지 이름). {@code floor}로 거래를 구분한다. 값은 가짜다. */
    private static AptTradeItem trade(String aptSeq, int floor) {
        return new AptTradeItem(
                "수동이관단지", aptSeq, "2026", "9", Integer.toString(10 + floor), "150,000", "59.99", Integer.toString(floor),
                null, null, null, null, GANGNAM, "10100", "", null, "역삼동", "100", "2001"
        );
    }

    /**
     * 역삼동 실거래(도로명 = 대상 아파트 주소 "이관대상로 1", 단지명 = 대상 아파트 이름). {@code floor}로 거래를 구분한다. 값은 가짜다.
     */
    private static AptTradeItem roadTrade(String aptSeq, int floor) {
        return new AptTradeItem(
                "이관대상단지", aptSeq, "2026", "9", Integer.toString(10 + floor), "160,000", "84.99", Integer.toString(floor),
                null, "이관대상로", "00001", "00000", GANGNAM, "10100", "", null, "역삼동", "100", "2001"
        );
    }

    private void givenTrades(List<AptTradeItem> trades) {
        when(tradeClient.fetch(GANGNAM, DEAL_YM)).thenReturn(new TradeFetchResult(trades, trades.size(), 1));
    }

    private JobExecution run() throws Exception {
        return jobLauncher.run(transactionSyncJob, new JobParametersBuilder()
                .addString("runKey", "20261026_%03d".formatted(RUN_SEQUENCE.incrementAndGet()))
                .addString("fromYm", DEAL_YM)
                .addString("toYm", DEAL_YM)
                .toJobParameters());
    }

    private List<Map<String, Object>> transactions(String aptSeq) {
        return jdbcTemplate.queryForList("""
                SELECT apartment_id, match_method FROM apartment_transaction WHERE apt_seq = ? ORDER BY id
                """, aptSeq);
    }

    private int count(String sql, Object... parameters) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, parameters);
        return count == null ? 0 : count;
    }
}
