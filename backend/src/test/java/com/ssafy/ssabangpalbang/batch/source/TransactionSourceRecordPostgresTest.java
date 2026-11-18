package com.ssafy.ssabangpalbang.batch.source;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot.ActiveRule;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionTarget;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.transaction.TradeReadItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncProcessor;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncWriter;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncWriter.WriteResult;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-207 원문 보관({@code transaction_source_record})을 실제 PostgreSQL(Flyway 전체)에서 검증한다. 160 Processor·Writer를
 * Chunk 트랜잭션처럼 묶어 호출한다(Job 없이). 원문 신규·반복(seen_count)·정정(같은 dedup_key 새 행)·쌍둥이(두 원문)·결손·제외 원문
 * 보관, 원장 {@code excluded_count}, Chunk 롤백 시 원문도 롤백. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class TransactionSourceRecordPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String DEDUP_KEY = "T207S-1|2026-09-15|84.96|12|101";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;
    private static TransactionTemplate transactionTemplate;
    private static TransactionSyncWriter writer;

    private long apartmentId;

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
        jdbcTemplate = new JdbcTemplate(dataSource);
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        writer = new TransactionSyncWriter(
                jdbcTemplate,
                new IngestGapRepository(jdbcTemplate),
                new IngestTaskLedgerRepository(jdbcTemplate),
                new ObjectMapper()
        );
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM transaction_source_record");
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T207S-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T207S-%'");
    }

    @Test
    void 처음_보는_원문은_1행_seen_count_1이고_같은_내용을_다시_받으면_행_수는_그대로_seen_count_2다() {
        apartmentId = apartment();
        List<AptTradeItem> items = List.of(trade("T207S-1", "285,000", "12"), trade("T207S-2", "150,000", "3"));

        String firstRun = write(processor(), items).runKey();
        Timestamp firstSeen = jdbcTemplate.queryForObject(
                "SELECT max(last_seen_at) FROM transaction_source_record", Timestamp.class
        );
        String secondRun = write(processor(), items).runKey();

        assertThat(sourceCount()).isEqualTo(2);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT dedup_key, gap_key, lawd_code, deal_ym, seen_count, first_seen_run_key, last_seen_run_key,
                       last_seen_at, payload ->> 'jibun' AS jibun, payload ->> 'buildYear' AS build_year,
                       payload ->> 'serviceKey' IS NOT NULL AS has_service_key
                FROM transaction_source_record ORDER BY dedup_key
                """);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row).containsEntry("seen_count", 2)
                    .containsEntry("first_seen_run_key", firstRun)
                    .containsEntry("last_seen_run_key", secondRun)
                    .containsEntry("lawd_code", "11680")
                    .containsEntry("deal_ym", "202609")
                    .containsEntry("jibun", "123-4")
                    .containsEntry("build_year", "2004")
                    .containsEntry("has_service_key", false);
            assertThat((Timestamp) row.get("last_seen_at")).isAfterOrEqualTo(firstSeen);
            assertThat(row.get("dedup_key")).isEqualTo(row.get("gap_key"));
        });
    }

    @Test
    void 가격만_바뀐_거래가_오면_같은_dedup_key의_원문이_2행이_된다() {
        apartmentId = apartment();
        write(processor(), List.of(trade("T207S-1", "285,000", "12")));

        write(processor(), List.of(trade("T207S-1", "280,000", "12")));

        assertThat(jdbcTemplate.queryForList(
                "SELECT payload ->> 'dealAmount' FROM transaction_source_record WHERE dedup_key = ? ORDER BY id",
                String.class, DEDUP_KEY
        )).containsExactly("285,000", "280,000");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT price FROM apartment_transaction WHERE dedup_key = ?", Long.class, DEDUP_KEY
        )).isEqualTo(280_000L);
    }

    @Test
    void 쌍둥이로_합쳐진_두_원문이_모두_보관되고_거래는_1행이다() {
        apartmentId = apartment();
        AptTradeItem high = trade("T207S-1", "285,000", "12");
        AptTradeItem low = new AptTradeItem(
                "백칠단지", "T207S-1", "2026", "9", "15", "280,000", "84.9588", "12", null,
                "이백칠로", "00001", "00000", "11680", "10100", "101", null, "역삼동", "123-4", "2004"
        );

        WriteResult result = write(processor(), List.of(new TradeReadItem(low, high), new TradeReadItem(high, high)))
                .result();

        assertThat(result).isEqualTo(new WriteResult(2, 2, 1, 0, 0));
        assertThat(sourceCount()).isEqualTo(2);
        assertThat(jdbcTemplate.queryForList(
                "SELECT payload ->> 'excluUseAr' FROM transaction_source_record WHERE dedup_key = ? ORDER BY id",
                String.class, DEDUP_KEY
        )).containsExactlyInAnyOrder("84.9588", "84.9612");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE dedup_key = ?", Integer.class, DEDUP_KEY
        )).isEqualTo(1);
    }

    @Test
    void 결손_원문과_제외_원문도_보관하고_원장은_fetched_matched_gap_excluded로_센다() {
        apartmentId = apartment();
        IngestExclusionSnapshot exclusions = IngestExclusionSnapshot.of(List.of(
                new ActiveRule(1L, IngestExclusionTarget.complex("T207S-X", ""))
        ));
        TransactionSyncProcessor processor = new TransactionSyncProcessor(matcher(), exclusions);
        List<AptTradeItem> items = List.of(
                trade("T207S-1", "285,000", "12"),
                tradeOnRoad("T207S-U", "없는로"),
                tradeOnRoad("T207S-X", "이백칠로")
        );

        Written written = write(processor, items);

        assertThat(written.result()).isEqualTo(new WriteResult(3, 1, 1, 0, 1, 1));
        assertThat(sourceCount()).isEqualTo(3);
        assertThat(jdbcTemplate.queryForMap("""
                SELECT fetched_count, matched_count, gap_count, excluded_count
                FROM transaction_ingest_task WHERE id = ?
                """, written.taskId())).containsEntry("fetched_count", 3)
                .containsEntry("matched_count", 1)
                .containsEntry("gap_count", 1)
                .containsEntry("excluded_count", 1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE gap_key LIKE 'T207S-X%'", Integer.class
        )).as("제외된 거래는 결손을 만들지 않는다").isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq = 'T207S-X'", Integer.class
        )).as("제외된 거래는 도로명이 맞아도 저장하지 않는다").isZero();
    }

    @Test
    void Chunk_트랜잭션이_롤백되면_원문도_남지_않는다() {
        apartmentId = apartment();
        long taskId = task();
        List<TransactionSyncItem> items = List.of(processor().process(new TradeReadItem(
                trade("T207S-1", "285,000", "12"), trade("T207S-1", "285,000", "12")
        )));

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            writer.write(taskId, items);
            throw new IllegalStateException("롤백 유도(테스트)");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(sourceCount()).isZero();
    }

    // ---------------------------------------------------------------------

    private Written write(TransactionSyncProcessor processor, List<?> inputs) {
        long taskId = task();
        List<TransactionSyncItem> items = new ArrayList<>();
        for (Object input : inputs) {
            TradeReadItem read = input instanceof TradeReadItem item ? item : TradeReadItem.of((AptTradeItem) input);
            items.add(processor.process(read));
        }
        WriteResult result = transactionTemplate.execute(status -> writer.write(taskId, items));
        String runKey = jdbcTemplate.queryForObject(
                "SELECT run_key FROM transaction_ingest_task WHERE id = ?", String.class, taskId
        );
        return new Written(taskId, runKey, result);
    }

    private TransactionSyncProcessor processor() {
        return new TransactionSyncProcessor(matcher());
    }

    private ApartmentMatcher matcher() {
        return new ApartmentMatcher(ApartmentMatchSnapshot.of(
                List.of(new ApartmentRow(apartmentId, "백칠단지", "서울특별시 강남구 이백칠로 1", "역삼동", "1168010100", "11680")),
                List.<MatchRuleRow>of()
        ));
    }

    private long task() {
        return jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES (?, '11680', '202609', 'RUNNING')
                RETURNING id
                """, Long.class, "20261023_%03d".formatted(RUN_SEQUENCE.incrementAndGet()));
    }

    private long apartment() {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude)
                VALUES ('T207S-A', '백칠단지', '서울특별시 강남구 이백칠로 1', '11680', '역삼동', '1168010100', 127.03, 37.50)
                RETURNING id
                """, Long.class);
    }

    private int sourceCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM transaction_source_record", Integer.class);
    }

    private static AptTradeItem trade(String aptSeq, String price, String floor) {
        return new AptTradeItem(
                "백칠단지", aptSeq, "2026", "9", "15", price, "84.9612", floor, null,
                "이백칠로", "00001", "00000", "11680", "10100", "101", null, "역삼동", "123-4", "2004"
        );
    }

    private static AptTradeItem tradeOnRoad(String aptSeq, String road) {
        return new AptTradeItem(
                "미등록" + aptSeq, aptSeq, "2026", "9", "15", "100,000", "59.9", "7", null,
                road, "00001", "00000", "11680", "10100", "", null, "역삼동", null, null
        );
    }

    private record Written(long taskId, String runKey, WriteResult result) {
    }
}
