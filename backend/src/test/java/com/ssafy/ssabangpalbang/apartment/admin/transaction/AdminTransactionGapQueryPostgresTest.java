package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.LegalDong;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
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

import java.util.List;
import java.util.Map;

import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.entry;

/**
 * S15P31F104-207 결손 묶음·목록·원문 조회를 실제 PostgreSQL(Flyway 전체)에서 검증한다. aptSeq {@code T207Q-X} PENDING 결손 12건
 * (101동 7, 102동 5, 2026-08·09 각 6건, 1건은 후보 2개 AMBIGUOUS_MATCH), 살아 있는 동 규칙 1개, 저장 거래 2건. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class AdminTransactionGapQueryPostgresTest {

    private static final String PREFIX = "T207Q-";
    private static final String X = "T207Q-X";
    private static final String W = "T207Q-W";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static AdminTransactionPostgresFixtures fixtures;
    private static JdbcTemplate jdbcTemplate;

    private AdminTransactionGapQueryService service;
    private long apartmentA;
    private long apartmentB;
    private long ambiguousGap;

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
        service = fixtures.queryService();
        apartmentA = fixtures.apartment(PREFIX + "A", "조회단지에이");
        apartmentB = fixtures.apartment(PREFIX + "B", "조회단지비");
        for (int floor = 1; floor <= 7; floor++) {
            AptTradeItem item = trade(X, "101", floor <= 4 ? 8 : 9, floor);
            if (floor == 1) {
                ambiguousGap = fixtures.pendingGap(item, "AMBIGUOUS_MATCH",
                        "candidateApartmentIds=" + apartmentA + "," + apartmentB
                                + " stage=ROAD_ADDRESS, candidates=2, keys=[rule=T207Q-X|101, road=11680|없는길|1|0]");
            } else {
                fixtures.pendingGap(item);
            }
        }
        for (int floor = 1; floor <= 5; floor++) {
            fixtures.pendingGap(trade(X, "102", floor <= 2 ? 8 : 9, floor));
        }
        fixtures.pendingGap(trade(W, "", 9, 1));
        fixtures.pendingGap(trade(W, "", 9, 2));
        // aptSeq가 없는 결손(RAW 키)은 묶음에 들어가지 않는다
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', 'RAW:t207q', '{"dealYear":"2026"}'::jsonb, 'INVALID_FIELD')
                """);
        jdbcTemplate.update("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, created_by) VALUES (?, '103', ?, 9)
                """, X, apartmentA);
        fixtures.storedTransaction(X, "103", 1, apartmentA);
        fixtures.storedTransaction(X, "103", 2, apartmentA);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        fixtures.cleanup(PREFIX);
    }

    @Test
    void 묶음_조회는_aptSeq별로_동_월_사유별_건수와_원문_지번_건축연도_후보_규칙_저장_거래를_준다() {
        PageResponse<TransactionGapGroupItem> page = service.getGroups(null, null, null, null);

        assertThat(page.totalElements()).as("aptSeq 없는 결손은 묶지 않는다").isEqualTo(2);
        assertThat(page.content()).extracting(TransactionGapGroupItem::aptSeq).containsExactly(X, W);
        TransactionGapGroupItem group = page.content().get(0);
        assertThat(group.pendingGapCount()).isEqualTo(12);
        assertThat(group.countsByDong()).containsExactly(entry("101", 7), entry("102", 5));
        assertThat(group.countsByMonth()).containsExactly(entry("202608", 6), entry("202609", 6));
        assertThat(group.countsByReason()).containsOnly(entry("AMBIGUOUS_MATCH", 1), entry("APARTMENT_NOT_FOUND", 11));
        assertThat(group.aptNames()).containsExactly("미등록" + X);
        assertThat(group.sigunguCodes()).containsExactly("11680");
        assertThat(group.legalDongs()).containsExactly(new LegalDong("1168010100", "역삼동"));
        assertThat(group.roadAddresses()).containsExactly("없는길" + X + " 1");
        assertThat(group.jibuns()).contains("77-1", "77-7");
        assertThat(group.buildYears()).containsExactly("1999");
        assertThat(group.candidateApartmentIds()).containsExactly(apartmentA, apartmentB);
        assertThat(group.activeRules()).singleElement().satisfies(rule -> {
            assertThat(rule.aptDong()).isEqualTo("103");
            assertThat(rule.apartmentId()).isEqualTo(apartmentA);
            assertThat(rule.apartmentName()).isEqualTo("조회단지에이");
        });
        assertThat(group.storedTransactionCount()).isEqualTo(2);
        assertThat(group.linkedApartments()).singleElement().satisfies(link -> {
            assertThat(link.apartmentId()).isEqualTo(apartmentA);
            assertThat(link.transactionCount()).isEqualTo(2);
        });
        assertThat(page.content().get(1).countsByDong()).containsExactly(entry("", 2));
    }

    @Test
    void 묶음_조회는_시군구_사유로_거르고_페이지를_나눈다() {
        assertThat(service.getGroups("11650", null, null, null).totalElements()).isZero();
        PageResponse<TransactionGapGroupItem> ambiguous = service.getGroups("11680", "AMBIGUOUS_MATCH", 0, 10);
        assertThat(ambiguous.content()).singleElement().satisfies(group -> {
            assertThat(group.aptSeq()).isEqualTo(X);
            assertThat(group.pendingGapCount()).isEqualTo(1);
        });
        PageResponse<TransactionGapGroupItem> second = service.getGroups(null, null, 1, 1);
        assertThat(second.content()).extracting(TransactionGapGroupItem::aptSeq).containsExactly(W);
        assertThat(second.totalPages()).isEqualTo(2);
    }

    @Test
    void 결손_목록은_동_기간으로_거르고_시도_키_후보_원문_id를_준다() {
        AptTradeItem first = trade(X, "101", 8, 1);
        String gapKey = ((TradeNormalizer.Normalized) TradeNormalizer.normalize(first)).dedupKey();
        long taskId = jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES ('20261023_201', '11680', '202608', 'DONE') RETURNING id
                """, Long.class);
        new TransactionSourceRepository(jdbcTemplate).upsert(taskId, List.of(
                TransactionSourceRecord.of(TradeNormalizer.payload(first), gapKey, gapKey)
        ));

        PageResponse<TransactionGapItem> september = service.getGaps(X, "101", "202609", "202609", null, null, null);
        PageResponse<TransactionGapItem> august = service.getGaps(X, "101", "202608", "202608", null, null, null);

        assertThat(september.totalElements()).isEqualTo(3);
        assertThat(august.totalElements()).isEqualTo(4);
        TransactionGapItem ambiguous = august.content().stream()
                .filter(item -> item.id() == ambiguousGap)
                .findFirst()
                .orElseThrow();
        assertThat(ambiguous.triedKeys()).containsExactly("rule=T207Q-X|101", "road=11680|없는길|1|0");
        assertThat(ambiguous.candidateApartmentIds()).containsExactly(apartmentA, apartmentB);
        assertThat(ambiguous.sourceRecordIds()).hasSize(1);
        assertThat(ambiguous.payload().get("jibun").asText()).isEqualTo("77-1");
        assertThat(august.content()).filteredOn(item -> item.id() != ambiguousGap)
                .allSatisfy(item -> assertThat(item.sourceRecordIds()).isEmpty());
    }

    @Test
    void 원문이_없는_저장_거래는_sourceAvailable_false이고_원문이_있으면_true다() {
        String storedKey = X + "|2026-07-15|84.96|1|103";
        TransactionSourceResponse missing = service.getSources(storedKey, null);

        assertThat(missing.sourceAvailable()).isFalse();
        assertThat(missing.sources()).isEmpty();
        assertThat(missing.storedTransaction()).isNotNull();
        assertThat(missing.storedTransaction().apartmentId()).isEqualTo(apartmentA);

        long taskId = jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES ('20261023_202', '11680', '202607', 'DONE') RETURNING id
                """, Long.class);
        TransactionSourceRepository sources = new TransactionSourceRepository(jdbcTemplate);
        sources.upsert(taskId, List.of(TransactionSourceRecord.of(Map.of("aptSeq", X, "dealAmount", "100,000"), storedKey, storedKey)));
        sources.upsert(taskId, List.of(TransactionSourceRecord.of(Map.of("aptSeq", X, "dealAmount", "99,000"), storedKey, storedKey)));

        TransactionSourceResponse available = service.getSources(storedKey, null);

        assertThat(available.sourceAvailable()).isTrue();
        assertThat(available.keyType()).isEqualTo("DEDUP_KEY");
        assertThat(available.sources()).extracting(source -> source.payload().get("dealAmount").asText())
                .containsExactly("100,000", "99,000");
        assertThat(available.sources()).allSatisfy(source -> {
            assertThat(source.lawdCode()).isEqualTo("11680");
            assertThat(source.dealYm()).isEqualTo("202607");
            assertThat(source.firstSeenRunKey()).isEqualTo("20261023_202");
            assertThat(source.seenCount()).isEqualTo(1);
        });
    }

    @Test
    void 잘못된_조회_값은_400이다() {
        assertInvalid(catchThrowable(() -> service.getGroups("1168", null, null, null)), "districtCode");
        assertInvalid(catchThrowable(() -> service.getGroups(null, "NOPE", null, null)), "reasonCode");
        assertInvalid(catchThrowable(() -> service.getGroups(null, null, -1, null)), "page");
        assertInvalid(catchThrowable(() -> service.getGroups(null, null, null, 101)), "size");
        assertInvalid(catchThrowable(() -> service.getGaps(null, null, "2026-09", null, null, null, null)), "fromYm");
        assertInvalid(catchThrowable(() -> service.getGaps(null, null, "202610", "202609", null, null, null)), "fromYm");
        assertInvalid(catchThrowable(() -> service.getSources(null, null)), "dedupKey");
        assertInvalid(catchThrowable(() -> service.getSources("a", "b")), "dedupKey");
    }

    private static void assertInvalid(Throwable thrown, String field) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception -> {
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
            assertThat(exception.getData()).containsEntry("field", field);
        });
    }
}
