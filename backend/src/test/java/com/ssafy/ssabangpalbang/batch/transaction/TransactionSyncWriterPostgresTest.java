package com.ssafy.ssabangpalbang.batch.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncWriter.WriteResult;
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

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-160 Writer 계약: dedup_key UPSERT(가격·해제·매칭 갱신, 값이 같으면 변경없음, collected_at 유지),
 * Chunk 내 중복 키 합치기, 결손 기록·자동 해결, 원장 카운터 누적이 한 트랜잭션에서 일어나는지 실제 PostgreSQL에서 확인한다.
 */
@Tag("postgres")
@Testcontainers
class TransactionSyncWriterPostgresTest {

    private static final String KEY = "T160-1|2026-09-15|84.96|12|101";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;
    private static TransactionTemplate transactionTemplate;
    private static TransactionSyncWriter writer;

    private long taskId;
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
        jdbcTemplate = new JdbcTemplate(dataSource);
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        writer = new TransactionSyncWriter(
                jdbcTemplate,
                new IngestGapRepository(jdbcTemplate),
                new IngestTaskLedgerRepository(jdbcTemplate),
                new ObjectMapper()
        );
    }

    @BeforeEach
    void setUp() {
        taskId = jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES ('20261020_001', '11680', '202609', 'RUNNING')
                RETURNING id
                """, Long.class);
        apartmentA = apartment("T160-A");
        apartmentB = apartment("T160-B");
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T160-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T160-%'");
    }

    @Test
    void 신규는_INSERT_같은_값_재기록은_변경없음이고_행과_시각이_그대로다() {
        WriteResult first = write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));
        Map<String, Object> before = row(KEY);

        WriteResult second = write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));

        assertThat(first).isEqualTo(new WriteResult(1, 1, 1, 0, 0));
        assertThat(second).isEqualTo(new WriteResult(1, 1, 0, 0, 0));
        assertThat(row(KEY)).isEqualTo(before);
        assertThat(before).containsEntry("apartment_id", apartmentA)
                .containsEntry("deal_date", Date.valueOf(LocalDate.of(2026, 9, 15)))
                .containsEntry("exclusive_area", new BigDecimal("84.96"))
                .containsEntry("price", 285_000L)
                .containsEntry("floor", 12)
                .containsEntry("is_canceled", false)
                .containsEntry("apt_seq", "T160-1")
                .containsEntry("apt_dong", "101")
                .containsEntry("match_method", "ROAD_ADDRESS")
                .containsEntry("matcher_version", "match-v1");
    }

    @Test
    void 가격이_바뀌면_같은_행을_갱신하고_collected_at은_유지한다() {
        write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));
        Map<String, Object> before = row(KEY);

        WriteResult result = write(List.of(upsert(KEY, apartmentA, 280_000, false, null)));

        assertThat(result).isEqualTo(new WriteResult(1, 1, 0, 1, 0));
        Map<String, Object> after = row(KEY);
        assertThat(rowCount()).isEqualTo(1);
        assertThat(after.get("id")).isEqualTo(before.get("id"));
        assertThat(after.get("price")).isEqualTo(280_000L);
        assertThat(after.get("collected_at")).isEqualTo(before.get("collected_at"));
        assertThat((Timestamp) after.get("updated_at")).isAfter((Timestamp) before.get("updated_at"));
    }

    @Test
    void 해제가_반영되면_is_canceled와_canceled_date를_갱신한다() {
        write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));

        WriteResult result = write(List.of(upsert(KEY, apartmentA, 285_000, true, LocalDate.of(2026, 9, 20))));

        assertThat(result.updated()).isEqualTo(1);
        assertThat(row(KEY)).containsEntry("is_canceled", true)
                .containsEntry("canceled_date", Date.valueOf(LocalDate.of(2026, 9, 20)));
    }

    @Test
    void 매칭_결과가_바뀌면_apartment_id와_match_method를_갱신한다() {
        write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));

        WriteResult result = write(List.of(new TransactionSyncItem.Upsert(
                row(apartmentB, 285_000, false, null, MatchMethod.MANUAL_RULE), KEY
        )));

        assertThat(result.updated()).isEqualTo(1);
        assertThat(row(KEY)).containsEntry("apartment_id", apartmentB)
                .containsEntry("match_method", "MANUAL_RULE");
    }

    @Test
    void 같은_Chunk의_같은_키는_마지막_1건만_UPSERT하고_matched에는_모두_센다() {
        WriteResult result = write(List.of(
                upsert(KEY, apartmentA, 285_000, false, null),
                upsert(KEY, apartmentA, 280_000, false, null)
        ));

        assertThat(result).isEqualTo(new WriteResult(2, 2, 1, 0, 0));
        assertThat(rowCount()).isEqualTo(1);
        assertThat(row(KEY).get("price")).isEqualTo(280_000L);
    }

    @Test
    void 한_문장_행_수_한도를_넘는_Chunk도_나눠서_모두_저장한다() {
        List<TransactionSyncItem> items = new ArrayList<>();
        int size = TransactionSyncWriter.MAX_ROWS_PER_STATEMENT + 1;
        for (int index = 0; index < size; index++) {
            items.add(upsert("T160-1|2026-09-15|84.96|" + index + "|", apartmentA, 100_000, false, null));
        }

        WriteResult result = write(items);

        assertThat(result.inserted()).isEqualTo(size);
        assertThat(rowCount()).isEqualTo(size);
    }

    @Test
    void 결손이_반복되면_PENDING_1행을_유지하고_last_seen_at을_갱신한다() {
        WriteResult first = write(List.of(gap(KEY, GapReasonCode.APARTMENT_NOT_FOUND)));
        Timestamp firstSeen = jdbcTemplate.queryForObject(
                "SELECT last_seen_at FROM ingest_gap WHERE gap_key = ?", Timestamp.class, KEY
        );

        WriteResult second = write(List.of(gap(KEY, GapReasonCode.APARTMENT_NOT_FOUND)));

        assertThat(first).isEqualTo(new WriteResult(1, 0, 0, 0, 1));
        assertThat(second).isEqualTo(new WriteResult(1, 0, 0, 0, 1));
        List<Map<String, Object>> gaps = jdbcTemplate.queryForList("""
                SELECT data_type, task_type, task_id, status, reason_code, reason_detail, matcher_version,
                       last_seen_at, payload::text AS payload
                FROM ingest_gap WHERE gap_key = ?
                """, KEY);
        assertThat(gaps).singleElement().satisfies(gap -> {
            assertThat(gap.get("data_type")).isEqualTo("TRANSACTION");
            assertThat(gap.get("task_type")).isEqualTo("TRANSACTION_INGEST");
            assertThat(gap.get("task_id")).isEqualTo(taskId);
            assertThat(gap.get("status")).isEqualTo("PENDING");
            assertThat(gap.get("reason_code")).isEqualTo("APARTMENT_NOT_FOUND");
            assertThat(gap.get("reason_detail")).isEqualTo("미매칭 테스트");
            assertThat(gap.get("matcher_version")).isEqualTo("match-v1");
            assertThat((Timestamp) gap.get("last_seen_at")).isAfter(firstSeen);
            assertThat((String) gap.get("payload"))
                    .contains("\"aptSeq\": \"T160-1\"")
                    .doesNotContain("serviceKey");
        });
    }

    @Test
    void 저장에_성공한_키의_PENDING_결손은_같은_트랜잭션에서_BATCH로_해결된다() {
        write(List.of(gap(KEY, GapReasonCode.APARTMENT_NOT_FOUND)));

        write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));

        Map<String, Object> gap = jdbcTemplate.queryForMap(
                "SELECT status, resolved_by, resolved_at FROM ingest_gap WHERE gap_key = ?", KEY
        );
        assertThat(gap).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        assertThat(gap.get("resolved_at")).isNotNull();
    }

    @Test
    void 원장_카운터는_Chunk마다_누적되고_fetched는_matched와_gap의_합이다() {
        write(List.of(upsert(KEY, apartmentA, 285_000, false, null), gap("T160-9|x", GapReasonCode.PARSE_ERROR)));
        write(List.of(
                upsert(KEY, apartmentA, 280_000, false, null),
                upsert("T160-2|2026-09-15|59.40|3|", apartmentA, 100_000, false, null)
        ));

        Map<String, Object> task = jdbcTemplate.queryForMap("""
                SELECT fetched_count, matched_count, inserted_count, updated_count, gap_count
                FROM transaction_ingest_task WHERE id = ?
                """, taskId);
        assertThat(task).containsEntry("fetched_count", 4)
                .containsEntry("matched_count", 3)
                .containsEntry("inserted_count", 2)
                .containsEntry("updated_count", 1)
                .containsEntry("gap_count", 1);
    }

    @Test
    void Chunk_기록이_실패하면_거래_결손_해결_카운터가_모두_롤백된다() {
        write(List.of(gap(KEY, GapReasonCode.APARTMENT_NOT_FOUND)));
        // 테스트용 제약 위반 주입: Writer의 마지막 단계(원장 카운터 누적)만 실패한다. 그 앞의 UPSERT(2개 문장)·결손 해결·
        // 결손 기록은 이미 실행된 뒤라, 트랜잭션이 롤백되지 않으면 아래 검증이 실패한다.
        jdbcTemplate.execute("""
                ALTER TABLE transaction_ingest_task
                    ADD CONSTRAINT ck_test_160_ledger_fail CHECK (fetched_count <= 1) NOT VALID
                """);
        List<TransactionSyncItem> items = new ArrayList<>();
        items.add(gap("T160-9|x", GapReasonCode.PARSE_ERROR));
        items.add(upsert(KEY, apartmentA, 285_000, false, null));
        for (int index = 0; index < TransactionSyncWriter.MAX_ROWS_PER_STATEMENT; index++) {
            items.add(upsert("T160-1|2026-09-15|84.96|" + index + "|", apartmentA, 100_000, false, null));
        }
        try {
            assertThatThrownBy(() -> write(items)).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("ck_test_160_ledger_fail");
        } finally {
            jdbcTemplate.execute("ALTER TABLE transaction_ingest_task DROP CONSTRAINT ck_test_160_ledger_fail");
        }

        assertThat(rowCount()).as("두 UPSERT 문장 모두 롤백").isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ingest_gap WHERE gap_key = ?", String.class, KEY
        )).as("결손 해결 롤백").isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE gap_key = 'T160-9|x'", Integer.class
        )).as("결손 기록 롤백").isZero();
        assertThat(jdbcTemplate.queryForMap("""
                SELECT fetched_count, matched_count, inserted_count, gap_count
                FROM transaction_ingest_task WHERE id = ?
                """, taskId)).containsEntry("fetched_count", 1)
                .containsEntry("matched_count", 0)
                .containsEntry("inserted_count", 0)
                .containsEntry("gap_count", 1);
    }

    @Test
    void 저장된_거래가_이번_수집에서_매칭에_실패하면_행을_떼어내고_같은_키로_PENDING을_남긴다() {
        String ambiguousKey = "T160-1|2026-09-15|84.96|13|101";
        String matcherInvalidKey = "T160-1|2026-09-15|84.96|14|101";
        write(List.of(
                upsert(KEY, apartmentA, 285_000, false, null),
                upsert(ambiguousKey, apartmentA, 285_000, false, null),
                upsert(matcherInvalidKey, apartmentA, 285_000, false, null)
        ));

        // 2026-10-21 사용자 결정 D2: apartment_id NOT NULL이라 미매칭 거래는 행으로 둘 수 없다.
        WriteResult result = write(List.of(
                gap(KEY, GapReasonCode.APARTMENT_NOT_FOUND),
                gap(ambiguousKey, GapReasonCode.AMBIGUOUS_MATCH),
                gap(matcherInvalidKey, GapReasonCode.INVALID_FIELD)
        ));

        assertThat(result).isEqualTo(new WriteResult(3, 0, 0, 0, 3));
        assertThat(rowCount()).isZero();
        assertThat(jdbcTemplate.queryForList(
                "SELECT gap_key FROM ingest_gap WHERE status = 'PENDING' ORDER BY gap_key", String.class
        )).containsExactly(KEY, ambiguousKey, matcherInvalidKey);
    }

    @Test
    void 정규화_결손은_같은_키의_저장_거래를_떼어내지_않는다() {
        write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));

        write(List.of(gap(KEY, GapReasonCode.PARSE_ERROR), gap("RAW:abc", GapReasonCode.INVALID_FIELD)));

        assertThat(rowCount()).as("PARSE_ERROR·RAW 키 결손은 매칭 실패가 아니다").isEqualTo(1);
    }

    @Test
    void 떼어내기도_Chunk_기록이_실패하면_롤백된다() {
        write(List.of(upsert(KEY, apartmentA, 285_000, false, null)));
        jdbcTemplate.execute("""
                ALTER TABLE transaction_ingest_task
                    ADD CONSTRAINT ck_test_160_detach_fail CHECK (gap_count = 0) NOT VALID
                """);
        try {
            assertThatThrownBy(() -> write(List.of(gap(KEY, GapReasonCode.APARTMENT_NOT_FOUND))))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.execute("ALTER TABLE transaction_ingest_task DROP CONSTRAINT ck_test_160_detach_fail");
        }

        assertThat(rowCount()).as("행 삭제 롤백").isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class))
                .as("결손 기록 롤백").isZero();
    }

    private WriteResult write(List<? extends TransactionSyncItem> items) {
        return transactionTemplate.execute(status -> writer.write(taskId, items));
    }

    private long apartment(String complexCode) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, address, district_code, longitude, latitude)
                VALUES (?, '백육십테스트', '서울특별시 강남구 백육십로 160', '11680', 127.03, 37.50)
                RETURNING id
                """, Long.class, complexCode);
    }

    private Map<String, Object> row(String dedupKey) {
        return jdbcTemplate.queryForMap("SELECT * FROM apartment_transaction WHERE dedup_key = ?", dedupKey);
    }

    private int rowCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction WHERE apt_seq LIKE 'T160-%'", Integer.class
        );
    }

    private static TransactionSyncItem.Upsert upsert(
            String dedupKey,
            long apartmentId,
            long price,
            boolean canceled,
            LocalDate canceledDate
    ) {
        return new TransactionSyncItem.Upsert(
                row(apartmentId, price, canceled, canceledDate, MatchMethod.ROAD_ADDRESS), dedupKey
        );
    }

    private static TransactionRow row(
            long apartmentId,
            long price,
            boolean canceled,
            LocalDate canceledDate,
            MatchMethod method
    ) {
        return new TransactionRow(
                apartmentId, LocalDate.of(2026, 9, 15), new BigDecimal("84.96"), price, 12,
                canceled, canceledDate, "T160-1", "101", method, "match-v1"
        );
    }

    private static TransactionSyncItem.Gap gap(String gapKey, GapReasonCode reason) {
        return new TransactionSyncItem.Gap(
                gapKey, reason, "미매칭 테스트", "match-v1",
                Map.of("aptSeq", "T160-1", "aptNm", "미등록단지", "dealAmount", "285,000")
        );
    }
}
