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
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-23 챗봇 실거래 답변의 건수와 상세 화면 실거래 목록의 건수가 같은지 실제 PostgreSQL에서 확인한다.
 *
 * <p>챗봇 SQL은 {@code ai/app/repositories/transaction_evidence_repository.py}의 문자열을 그대로 읽어 실행한다
 * (복사본을 두지 않아 한쪽만 바뀌면 이 테스트가 깨진다). 상세 화면은 {@code transactionFilter}의
 * {@code exclusiveArea}·{@code fromDate}를 실거래 목록 API에 그대로 넘기므로, 같은 값으로 만든
 * {@link ApartmentTransactionSearchCondition}의 조회 건수와 비교한다. 값은 모두 가짜다.
 */
@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class ChatbotTransactionFilterParityPostgresTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 30);
    private static final LocalDate FROM = LocalDate.of(2026, 4, 30);
    private static final Path AI_REPOSITORY =
            Path.of("..", "ai", "app", "repositories", "transaction_evidence_repository.py");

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

    @BeforeEach
    void setUp() {
        apartmentId = apartment("T23-A");
        Long otherApartmentId = apartment("T23-B");

        // 기간 안, 고른 면적(84.97) 창 ±0.05 안: 84.92·84.97·85.02(경계), 가격 없는 거래 포함
        transaction(apartmentId, "2026-04-30", "84.97", 120000L, false);
        transaction(apartmentId, "2026-07-21", "84.92", 118000L, false);
        transaction(apartmentId, "2026-09-05", "85.02", 125000L, false);
        transaction(apartmentId, "2026-10-30", "84.97", null, false);
        // 제외되어야 하는 행: 창 밖 면적, 기간 앞, 해제, 오늘 이후, 다른 단지
        transaction(apartmentId, "2026-08-01", "84.91", 117000L, false);
        transaction(apartmentId, "2026-08-02", "85.03", 126000L, false);
        transaction(apartmentId, "2026-04-29", "84.97", 119000L, false);
        transaction(apartmentId, "2026-06-15", "84.97", 121000L, true);
        transaction(apartmentId, "2026-10-31", "84.97", 130000L, false);
        transaction(otherApartmentId, "2026-06-01", "84.97", 99000L, false);
        // 다른 면적형
        transaction(apartmentId, "2026-05-10", "59.97", 80000L, false);
        transaction(apartmentId, "2026-09-20", "59.97", 82000L, false);
    }

    @Test
    void chatbotCountForAskedAreaEqualsDetailListCount() throws IOException {
        // 질문 "85㎡": ±1.5㎡ 안에서 가장 가까운 실제 면적형 85.02를 고른다.
        // 그 창(84.97~85.07)에는 84.97 두 건·85.02·85.03이 들어간다.
        BigDecimal resolved = resolveArea(85.0);
        assertThat(resolved).isEqualByComparingTo("85.02");

        long chatbotCount = chatbotCount(
                resolved.subtract(new BigDecimal("0.05")), resolved.add(new BigDecimal("0.05")));
        long detailCount = detailCount(resolved.doubleValue());

        assertThat(chatbotCount).isEqualTo(4);
        assertThat(detailCount).isEqualTo(chatbotCount);
    }

    @Test
    void chatbotCountWithoutAreaEqualsDetailListCount() throws IOException {
        long chatbotCount = chatbotCount(null, null);
        long detailCount = detailCount(null);

        assertThat(chatbotCount).isEqualTo(8);
        assertThat(detailCount).isEqualTo(chatbotCount);
    }

    private BigDecimal resolveArea(double center) throws IOException {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("apartment_id", apartmentId)
                .addValue("since", FROM)
                .addValue("until", TODAY)
                .addValue("area_min", BigDecimal.valueOf(center - 1.5))
                .addValue("area_max", BigDecimal.valueOf(center + 1.5))
                .addValue("center", BigDecimal.valueOf(center));
        return named().queryForObject(aiSql("RESOLVE_EXCLUSIVE_AREA"), params, BigDecimal.class);
    }

    private long chatbotCount(BigDecimal areaMin, BigDecimal areaMax) throws IOException {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("apartment_id", apartmentId)
                .addValue("since", FROM)
                .addValue("until", TODAY)
                .addValue("area_min", areaMin, java.sql.Types.NUMERIC)
                .addValue("area_max", areaMax, java.sql.Types.NUMERIC);
        return named().queryForObject(
                aiSql("SUMMARIZE_TRANSACTIONS"), params, (rs, rowNum) -> rs.getLong("cnt"));
    }

    private long detailCount(Double exclusiveArea) {
        // 앱은 fromDate만 보내고 toDate는 비워 서버 기본값(오늘)을 쓴다.
        ApartmentTransactionSearchCondition condition = ApartmentTransactionSearchCondition.of(
                exclusiveArea, null, FROM, null, "DEAL_DATE_DESC", TODAY);
        Page<ApartmentTransaction> page = apartmentTransactionRepository.search(
                apartmentId,
                condition.areaMin(),
                condition.areaMax(),
                condition.startDate(),
                condition.endDate(),
                PageRequest.of(0, 100, condition.sort().toSort())
        );
        return page.getTotalElements();
    }

    /** 파이썬 상수 {@code NAME = """..."""}를 읽어 {@code %(x)s}를 {@code :x}로 바꾼다. */
    private static String aiSql(String name) throws IOException {
        String source = Files.readString(AI_REPOSITORY, StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile(name + " = \"\"\"(.*?)\"\"\"", Pattern.DOTALL).matcher(source);
        assertThat(matcher.find()).as("%s in %s", name, AI_REPOSITORY).isTrue();
        return matcher.group(1).replaceAll("%\\((\\w+)\\)s", ":$1");
    }

    private NamedParameterJdbcTemplate named() {
        return new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    private Long apartment(String complexCode) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, ?, 127.0, 37.5)
                RETURNING id
                """, Long.class, complexCode, complexCode + " 단지");
    }

    private void transaction(
            Long targetApartmentId, String dealDate, String area, Long price, boolean canceled
    ) {
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction
                    (apartment_id, deal_date, exclusive_area, price, floor, is_canceled, dedup_key, collected_at)
                VALUES (?, ?, ?::numeric, ?, 5, ?, ?, ?)
                """,
                targetApartmentId,
                java.sql.Date.valueOf(dealDate),
                area,
                price,
                canceled,
                "T23-" + System.nanoTime(),
                Timestamp.from(Instant.parse("2026-10-30T00:00:00Z")));
    }
}
