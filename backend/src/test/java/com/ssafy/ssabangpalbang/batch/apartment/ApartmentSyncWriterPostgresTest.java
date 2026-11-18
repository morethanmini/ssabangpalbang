package com.ssafy.ssabangpalbang.batch.apartment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSyncWriter.WriteResult;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-158 Writer 계약: complex_code UPSERT, null 유지, 변경 시에만 UPDATE, 결손 기록·자동 해결,
 * 원장 카운터 누적이 한 트랜잭션에서 일어나는지 실제 PostgreSQL에서 확인한다.
 */
@Tag("postgres")
@Testcontainers
class ApartmentSyncWriterPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;
    private static TransactionTemplate transactionTemplate;
    private static ApartmentSyncWriter writer;

    private long taskId;

    @Test
    void historicalExclusionsDoNotReturnOnRepeatedSync() {
        String excluded = "A10019992";
        var items = List.of(upsert(excluded, 101), upsert("T158-visible", 100));
        write(items);
        write(items);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment WHERE complex_code = ?",
                Integer.class, excluded)).isZero();
        assertThat(apartmentRow("T158-visible")).isNotNull();
    }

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
        writer = new ApartmentSyncWriter(
                jdbcTemplate,
                new IngestGapRepository(jdbcTemplate),
                new IngestTaskLedgerRepository(jdbcTemplate),
                new ObjectMapper()
        );
    }

    @BeforeEach
    void createTask() {
        taskId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment_ingest_task (run_key, lawd_code, status)
                VALUES ('20261020_001', '11680', 'RUNNING')
                RETURNING id
                """, Long.class);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T158-%'");
    }

    @Test
    void 신규는_INSERT_같은_값_재기록은_변경없음이고_id와_updated_at이_그대로다() {
        WriteResult first = write(List.of(upsert("T158-1", 1297), upsert("T158-2", 500)));
        Map<String, Object> before = apartmentRow("T158-1");

        WriteResult second = write(List.of(upsert("T158-1", 1297), upsert("T158-2", 500)));

        assertThat(first).isEqualTo(new WriteResult(2, 2, 0, 0));
        assertThat(second).isEqualTo(new WriteResult(2, 0, 0, 0));
        Map<String, Object> after = apartmentRow("T158-1");
        assertThat(after.get("id")).isEqualTo(before.get("id"));
        assertThat(after.get("updated_at")).isEqualTo(before.get("updated_at"));
    }

    @Test
    void 새_값이_null이면_기존_값을_유지하고_변경없음으로_센다() {
        write(List.of(upsert("T158-1", 1297)));
        Map<String, Object> before = apartmentRow("T158-1");

        // 좌표·name은 NOT NULL이라 Processor가 항상 채운다(기존 단지는 기존 좌표).
        WriteResult result = write(List.of(new ApartmentSyncItem.Upsert(
                "T158-1", "테스트단지", null, null, null, null, null,
                127.03, 37.50, null, null, null
        )));

        assertThat(result).isEqualTo(new WriteResult(1, 0, 0, 0));
        Map<String, Object> after = apartmentRow("T158-1");
        assertThat(after.get("household_count")).isEqualTo(1297);
        assertThat(after.get("address")).isEqualTo("서울특별시 강남구 역삼로 314");
        assertThat(after.get("longitude")).isEqualTo(127.03);
        assertThat(after.get("latitude")).isEqualTo(37.50);
        assertThat(after.get("parking_space_count")).isEqualTo(1300);
        assertThat(after.get("updated_at")).isEqualTo(before.get("updated_at"));
    }

    @Test
    void 값이_바뀐_필드가_있으면_UPDATE로_세고_id는_그대로다() {
        write(List.of(upsert("T158-1", 1297)));
        Map<String, Object> before = apartmentRow("T158-1");

        WriteResult result = write(List.of(upsert("T158-1", 1300)));

        assertThat(result).isEqualTo(new WriteResult(1, 0, 1, 0));
        Map<String, Object> after = apartmentRow("T158-1");
        assertThat(after.get("id")).isEqualTo(before.get("id"));
        assertThat(after.get("household_count")).isEqualTo(1300);
        assertThat((Timestamp) after.get("updated_at")).isAfter((Timestamp) before.get("updated_at"));
    }

    @Test
    void 같은_결손이_반복되면_PENDING_1행을_유지하고_last_seen_at을_갱신한다() {
        WriteResult first = write(List.of(gap("T158-9")));
        Timestamp firstSeen = jdbcTemplate.queryForObject(
                "SELECT last_seen_at FROM ingest_gap WHERE gap_key = 'T158-9'", Timestamp.class
        );

        WriteResult second = write(List.of(gap("T158-9")));

        assertThat(first).isEqualTo(new WriteResult(1, 0, 0, 1));
        assertThat(second).isEqualTo(new WriteResult(1, 0, 0, 1));
        List<Map<String, Object>> gaps = jdbcTemplate.queryForList("""
                SELECT data_type, task_type, task_id, status, reason_code, last_seen_at, payload::text AS payload
                FROM ingest_gap WHERE gap_key = 'T158-9'
                """);
        assertThat(gaps).singleElement().satisfies(row -> {
            assertThat(row.get("data_type")).isEqualTo("APARTMENT");
            assertThat(row.get("task_type")).isEqualTo("APARTMENT_INGEST");
            assertThat(row.get("task_id")).isEqualTo(taskId);
            assertThat(row.get("status")).isEqualTo("PENDING");
            assertThat(row.get("reason_code")).isEqualTo("GEOCODING_FAILED");
            assertThat((Timestamp) row.get("last_seen_at")).isAfter(firstSeen);
            assertThat((String) row.get("payload"))
                    .contains("\"kaptCode\": \"T158-9\"")
                    .doesNotContain("serviceKey");
        });
    }

    @Test
    void 저장에_성공한_단지의_PENDING_결손은_같은_트랜잭션에서_BATCH로_해결된다() {
        write(List.of(gap("T158-1")));

        write(List.of(upsert("T158-1", 1297)));

        Map<String, Object> gap = jdbcTemplate.queryForMap(
                "SELECT status, resolved_by, resolved_at FROM ingest_gap WHERE gap_key = 'T158-1'"
        );
        assertThat(gap.get("status")).isEqualTo("RESOLVED");
        assertThat(gap.get("resolved_by")).isEqualTo("BATCH");
        assertThat(gap.get("resolved_at")).isNotNull();
    }

    @Test
    void 원장_카운터는_Chunk마다_누적된다() {
        write(List.of(upsert("T158-1", 1297), gap("T158-9")));
        write(List.of(upsert("T158-1", 1297), upsert("T158-2", 10)));

        Map<String, Object> task = jdbcTemplate.queryForMap("""
                SELECT fetched_count, inserted_count, updated_count, gap_count
                FROM apartment_ingest_task WHERE id = ?
                """, taskId);
        assertThat(task).containsEntry("fetched_count", 4)
                .containsEntry("inserted_count", 2)
                .containsEntry("updated_count", 0)
                .containsEntry("gap_count", 1);
    }

    @Test
    void Chunk_기록이_실패하면_아파트_결손_해결_카운터가_모두_롤백된다() {
        write(List.of(gap("T158-1")));
        // UPSERT·결손 해결이 끝난 뒤 결손 기록(gap_key 200자 초과)에서 실패시킨다.
        ApartmentSyncItem.Gap tooLongKey = gap("T158-" + "x".repeat(300));

        assertThatThrownBy(() -> write(List.of(upsert("T158-1", 1297), tooLongKey)))
                .isInstanceOf(DataAccessException.class);

        Integer apartments = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment WHERE complex_code LIKE 'T158-%'", Integer.class
        );
        assertThat(apartments).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ingest_gap WHERE gap_key = 'T158-1'", String.class
        )).isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT fetched_count FROM apartment_ingest_task WHERE id = ?", Integer.class, taskId
        )).isEqualTo(1);
    }

    @Test
    void name이_null인_신규_단지는_DB_오류다() {
        ApartmentSyncItem.Upsert invalid = new ApartmentSyncItem.Upsert(
                "T158-3", null, null, null, null, null, null, 127.0, 37.0, null, null, null
        );

        assertThatThrownBy(() -> write(List.of(invalid)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private WriteResult write(List<? extends ApartmentSyncItem> items) {
        return transactionTemplate.execute(status -> writer.write(taskId, items));
    }

    private Map<String, Object> apartmentRow(String complexCode) {
        return jdbcTemplate.queryForMap("SELECT * FROM apartment WHERE complex_code = ?", complexCode);
    }

    private static ApartmentSyncItem.Upsert upsert(String complexCode, Integer householdCount) {
        return new ApartmentSyncItem.Upsert(
                complexCode, "테스트단지", "서울특별시 강남구 역삼로 314",
                "11680", "강남구", "역삼동", "1168010100",
                127.03, 37.50, householdCount, "2005-03", 1300
        );
    }

    private static ApartmentSyncItem.Gap gap(String complexCode) {
        return new ApartmentSyncItem.Gap(
                complexCode, ApartmentGapReason.GEOCODING_FAILED,
                Map.of("kaptCode", complexCode, "kaptName", "좌표없음단지")
        );
    }
}
