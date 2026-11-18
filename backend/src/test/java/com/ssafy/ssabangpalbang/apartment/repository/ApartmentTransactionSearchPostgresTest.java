package com.ssafy.ssabangpalbang.apartment.repository;

import com.ssafy.ssabangpalbang.apartment.domain.ApartmentTransaction;
import com.ssafy.ssabangpalbang.apartment.dto.request.ApartmentTransactionSearchCondition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-21 매매 실거래 조회 규칙을 실제 PostgreSQL(Flyway 전체 적용)에서 검증한다:
 * 취소 거래 제외, 면적 ±0.05㎡ 경계, 기간 양 끝 포함, 같은 거래일의 수집 시각 정렬, 빈 결과.
 * 값은 모두 가짜다.
 */
@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class ApartmentTransactionSearchPostgresTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 22);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId).asCompatibleSubstituteFor("postgres")
        )
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }

    @Autowired
    private ApartmentTransactionRepository apartmentTransactionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long apartmentId;
    private Long otherApartmentId;

    @BeforeEach
    void setUp() {
        apartmentId = apartment("T21-A");
        otherApartmentId = apartment("T21-B");
    }

    @Test
    void excludesCanceledTransactionsAndOtherApartments() {
        long normal = transaction(apartmentId, "2025-03-01", "84.80", false, "2025-03-05T00:00:00Z");
        transaction(apartmentId, "2025-03-02", "84.80", true, "2025-03-05T00:00:00Z");
        transaction(otherApartmentId, "2025-03-03", "84.80", false, "2025-03-05T00:00:00Z");

        Page<ApartmentTransaction> page = search(condition(null, null, null, null));

        assertThat(page.getContent()).extracting(ApartmentTransaction::getId).containsExactly(normal);
    }

    @Test
    void includesBothAreaBoundariesAndExcludesOutside() {
        long lower = transaction(apartmentId, "2025-01-01", "84.75", false, "2025-01-02T00:00:00Z");
        long upper = transaction(apartmentId, "2025-01-02", "84.85", false, "2025-01-03T00:00:00Z");
        transaction(apartmentId, "2025-01-03", "84.74", false, "2025-01-04T00:00:00Z");
        transaction(apartmentId, "2025-01-04", "84.86", false, "2025-01-05T00:00:00Z");

        Page<ApartmentTransaction> page = search(condition(84.8, null, null, "DEAL_DATE_ASC"));

        assertThat(page.getContent()).extracting(ApartmentTransaction::getId).containsExactly(lower, upper);
    }

    @Test
    void includesBothPeriodEnds() {
        transaction(apartmentId, "2024-12-31", "59.90", false, "2025-01-01T00:00:00Z");
        long first = transaction(apartmentId, "2025-01-01", "59.90", false, "2025-01-02T00:00:00Z");
        long last = transaction(apartmentId, "2025-06-30", "59.90", false, "2025-07-01T00:00:00Z");
        transaction(apartmentId, "2025-07-01", "59.90", false, "2025-07-02T00:00:00Z");

        Page<ApartmentTransaction> page = search(condition(
                null, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30), "DEAL_DATE_ASC"));

        assertThat(page.getContent()).extracting(ApartmentTransaction::getId).containsExactly(first, last);
    }

    @Test
    void filtersByYearWithoutAreaOnPostgres() {
        // 기간만 있고 면적이 없는 경우: 날짜 파라미터 형변환 전에는 PostgreSQL이 타입을 정하지 못해 실패했다.
        transaction(apartmentId, "2024-12-31", "84.80", false, "2025-01-01T00:00:00Z");
        long inYear = transaction(apartmentId, "2025-12-31", "84.80", false, "2026-01-01T00:00:00Z");

        Page<ApartmentTransaction> page = search(
                ApartmentTransactionSearchCondition.of(null, 2025, "DEAL_DATE_DESC", TODAY));

        assertThat(page.getContent()).extracting(ApartmentTransaction::getId).containsExactly(inYear);
    }

    @Test
    void ordersSameDealDateByCollectedAtThenId() {
        long early = transaction(apartmentId, "2025-05-10", "84.80", false, "2025-05-11T00:00:00Z");
        long late = transaction(apartmentId, "2025-05-10", "84.80", false, "2025-05-12T00:00:00Z");
        long sameTimeFirst = transaction(apartmentId, "2025-05-10", "84.80", false, "2025-05-13T00:00:00Z");
        long sameTimeSecond = transaction(apartmentId, "2025-05-10", "84.80", false, "2025-05-13T00:00:00Z");

        Page<ApartmentTransaction> desc = search(condition(null, null, null, "DEAL_DATE_DESC"));
        Page<ApartmentTransaction> asc = search(condition(null, null, null, "DEAL_DATE_ASC"));

        assertThat(desc.getContent()).extracting(ApartmentTransaction::getId)
                .containsExactly(sameTimeSecond, sameTimeFirst, late, early);
        assertThat(asc.getContent()).extracting(ApartmentTransaction::getId)
                .containsExactly(early, late, sameTimeFirst, sameTimeSecond);
    }

    @Test
    void returnsEmptyPageWhenNothingMatches() {
        transaction(apartmentId, "2020-01-01", "84.80", false, "2020-01-02T00:00:00Z");

        Page<ApartmentTransaction> page = search(condition(
                null, LocalDate.of(2025, 1, 1), null, null));

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    private ApartmentTransactionSearchCondition condition(
            Double exclusiveArea, LocalDate fromDate, LocalDate toDate, String sort
    ) {
        return ApartmentTransactionSearchCondition.of(exclusiveArea, null, fromDate, toDate, sort, TODAY);
    }

    private Page<ApartmentTransaction> search(ApartmentTransactionSearchCondition condition) {
        return apartmentTransactionRepository.search(
                apartmentId,
                condition.areaMin(),
                condition.areaMax(),
                condition.startDate(),
                condition.endDate(),
                PageRequest.of(0, 20, condition.sort().toSort())
        );
    }

    private Long apartment(String complexCode) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, ?, 127.0, 37.5)
                RETURNING id
                """, Long.class, complexCode, complexCode + " 단지");
    }

    private long transaction(
            Long targetApartmentId, String dealDate, String area, boolean canceled, String collectedAt
    ) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment_transaction
                    (apartment_id, deal_date, exclusive_area, price, floor, is_canceled, dedup_key, collected_at)
                VALUES (?, ?, ?::numeric, 100000, 5, ?, ?, ?)
                RETURNING id
                """, Long.class,
                targetApartmentId,
                java.sql.Date.valueOf(dealDate),
                area,
                canceled,
                "T21-" + System.nanoTime(),
                Timestamp.from(Instant.parse(collectedAt)));
    }
}
