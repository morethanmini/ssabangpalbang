package com.ssafy.ssabangpalbang.apartment.service;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dto.response.TransactionDataStatus;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-005(S15P31F104-22) 실거래 자료 상태를 실제 PostgreSQL(Flyway 전체)에서 검증한다. 원장·실거래·결손은 SQL로 넣으며 값은
 * 모두 가짜다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never"
})
@ActiveProfiles("test")
@Testcontainers
class TransactionDataStatusServicePostgresTest {

    private static final String GANGNAM = "11680";
    private static final String SEOCHO = "11650";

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
    private TransactionDataStatusService statusService;

    @Autowired
    private ApartmentService apartmentService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private AptTradeClient tradeClient;

    @MockitoBean
    private AptListClient listClient;

    @MockitoBean
    private AptBasisInfoClient basisInfoClient;

    @MockitoBean
    private KakaoGeocodingClient geocodingClient;

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T22-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T22-%'");
    }

    @Test
    void 아파트_상세가_실거래_자료_상태를_함께_조회한다() {
        assertThat(ReflectionTestUtils.getField(apartmentService, "transactionDataStatusService"))
                .isSameAs(statusService);
    }

    @Test
    void 시군구_코드가_5자리_숫자가_아니면_null이고_앞뒤_공백은_무시한다() {
        assertThat(statusService.getStatus(null)).isNull();
        assertThat(statusService.getStatus("1168")).isNull();
        assertThat(statusService.getStatus(" " + GANGNAM + " ").status()).isEqualTo("NOT_COLLECTED");
    }

    @Test
    void 원장이_없으면_보유_실거래의_최신일만_보이고_NOT_COLLECTED다() {
        long apartmentId = apartment("T22-0001", GANGNAM);
        transaction(apartmentId, "T22-k1", LocalDate.of(2026, 6, 30), false);

        TransactionDataStatus status = statusService.getStatus(GANGNAM);

        assertThat(status.status()).isEqualTo("NOT_COLLECTED");
        assertThat(status.latestDealDate()).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(status.lastSucceededAt()).isNull();
        assertThat(status.targetFromYm()).isNull();
        assertThat(status.pendingGapCount()).isZero();
    }

    @Test
    void 실패한_재실행과_같은_기간_재실행이_있어도_마지막_성공_시각과_기준일은_DB와_같다() {
        long gangnam = apartment("T22-0001", GANGNAM);
        long seocho = apartment("T22-0002", SEOCHO);
        transaction(gangnam, "T22-k1", LocalDate.of(2026, 9, 28), false);
        transaction(gangnam, "T22-k2", LocalDate.of(2026, 10, 2), true);
        transaction(seocho, "T22-k3", LocalDate.of(2026, 10, 15), false);
        OffsetDateTime firstSuccess = OffsetDateTime.now(ZoneOffset.UTC).minusHours(26).withNano(0);
        OffsetDateTime rerunSuccess = OffsetDateTime.now(ZoneOffset.UTC).minusHours(20).withNano(0);
        task("20261021_001", GANGNAM, "202609", "DONE", firstSuccess);
        task("20261021_001", GANGNAM, "202610", "DONE", firstSuccess);
        task("20261022_001", GANGNAM, "202609", "DONE", rerunSuccess);
        task("20261023_001", GANGNAM, "202610", "FAILED", OffsetDateTime.now(ZoneOffset.UTC));
        task("20261023_001", SEOCHO, "202608", "DONE", OffsetDateTime.now(ZoneOffset.UTC));
        task("20261023_002", GANGNAM, "202609", "RUNNING", null);
        gap("T22-g1", GANGNAM, "PENDING");
        gap("T22-g2", GANGNAM, "RESOLVED");
        gap("T22-g3", SEOCHO, "PENDING");

        TransactionDataStatus status = statusService.getStatus(GANGNAM);

        assertThat(status.status()).isEqualTo("FAILED");
        assertThat(status.latestDealDate()).isEqualTo(LocalDate.of(2026, 9, 28));
        assertThat(status.lastSucceededAt()).isAtSameInstantAs(rerunSuccess);
        assertThat(status.lastSucceededAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
        assertThat(status.targetFromYm()).isEqualTo("202608");
        assertThat(status.targetToYm()).isEqualTo("202610");
        assertThat(status.failedYms()).containsExactly("202610");
        assertThat(status.missingYms()).containsExactly("202608");
        assertThat(status.pendingGapCount()).isEqualTo(1);
    }

    private void task(String runKey, String lawdCode, String dealYm, String status, OffsetDateTime finishedAt) {
        jdbcTemplate.update("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status, started_at, finished_at)
                VALUES (?, ?, ?, ?, now(), ?)
                """, runKey, lawdCode, dealYm, status, finishedAt);
    }

    private long apartment(String complexCode, String districtCode) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude
                ) VALUES (?, '기준시점단지', '서울특별시 가짜로 22', ?, '가짜동', ?, 127.03, 37.50)
                RETURNING id
                """, Long.class, complexCode, districtCode, districtCode + "10100");
    }

    private void transaction(long apartmentId, String dedupKey, LocalDate dealDate, boolean canceled) {
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, exclusive_area, price, floor, is_canceled, dedup_key, apt_seq, apt_dong
                ) VALUES (?, ?, 84.96, 285000, 12, ?, ?, 'T22-1', '')
                """, apartmentId, dealDate, canceled, dedupKey);
    }

    private void gap(String gapKey, String lawdCode, String status) {
        boolean resolved = !"PENDING".equals(status);
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, gap_key, payload, reason_code, status, resolved_at, resolved_by)
                VALUES ('TRANSACTION', ?, jsonb_build_object('sggCd', ?::text), 'APARTMENT_NOT_FOUND', ?, ?, ?)
                """,
                gapKey, " " + lawdCode + " ", status,
                resolved ? OffsetDateTime.now() : null,
                resolved ? "BATCH" : null);
    }
}
