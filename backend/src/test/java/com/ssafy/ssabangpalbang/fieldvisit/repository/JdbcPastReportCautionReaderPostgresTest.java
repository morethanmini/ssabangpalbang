package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalog;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogLoader;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.PastReportCaution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI-010(S15P31F104-47) 과거 리포트 주의 분류 조회를 실제 PostgreSQL(Flyway 전체)에서 검증한다. 값은 모두 지어낸 것이다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class JdbcPastReportCautionReaderPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test",
                false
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
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired JdbcPastReportCautionReader reader;
    @Autowired ChecklistCatalogLoader catalogLoader;

    private long leader;
    private long apartment;
    private long otherApartment;

    @BeforeEach
    void setUp() {
        for (String table : List.of("report", "field_session", "study_member", "study", "apartment", "member")) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        leader = jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname) VALUES ('leader@example.com', 'hash', '스터디장')
                RETURNING id
                """, Long.class);
        apartment = apartment("AI010-A");
        otherApartment = apartment("AI010-B");
    }

    @Test
    void 열람_가능한_같은_단지_과거_리포트의_주의_분류만_읽는다() {
        ChecklistCatalog catalog = catalogLoader.get().orElseThrow();
        long current = report(apartment, "COMPLETED", false, false, "2026-10-25", "주차·차량", 5);
        report(apartment, "COMPLETED", false, false, "2026-10-20", "주차·차량", 2);
        report(apartment, "COMPLETED", false, false, "2026-09-01", "주차환경", 1);
        report(apartment, "CANCELED", false, true, "2026-10-22", "소음·환경", 3);
        report(apartment, "COMPLETED", true, false, "2026-10-23", "교통 접근", 3);
        report(otherApartment, "COMPLETED", false, false, "2026-10-24", "안전·재난", 3);

        Map<String, PastReportCaution> result = reader.read(apartment, current, catalog);

        assertThat(result).containsOnlyKeys("PRK");
        assertThat(result.get("PRK").reportCount()).isEqualTo(2);
        assertThat(result.get("PRK").lastVisitedOn()).isEqualTo(LocalDate.of(2026, 10, 20));
    }

    @Test
    void 숫자가_아닌_의견_수는_그_행만_무시하고_다른_리포트_신호는_남긴다() {
        ChecklistCatalog catalog = catalogLoader.get().orElseThrow();
        report(apartment, "COMPLETED", false, false, "2026-10-20", "주차·차량", 2);
        long broken = report(apartment, "COMPLETED", false, false, "2026-10-21", "소음·환경", 1);
        jdbcTemplate.update("""
                UPDATE report SET result_json = jsonb_set(result_json, '{categories,0,cautionOpinionCount}', '"많음"')
                WHERE study_id = ?
                """, broken);

        Map<String, PastReportCaution> result = reader.read(apartment, -1L, catalog);

        assertThat(result).containsOnlyKeys("PRK");
    }

    @Test
    void 상태만_취소이거나_취소_시각만_있어도_뺀다() {
        ChecklistCatalog catalog = catalogLoader.get().orElseThrow();
        report(apartment, "CANCELED", false, false, "2026-10-20", "주차·차량", 2);
        report(apartment, "COMPLETED", false, true, "2026-10-21", "소음·환경", 1);

        assertThat(reader.read(apartment, -1L, catalog)).isEmpty();
    }

    @Test
    void 과거_리포트가_없으면_빈_결과다() {
        assertThat(reader.read(apartment, -1L, catalogLoader.get().orElseThrow())).isEmpty();
    }

    private long apartment(String code) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude) VALUES (?, ?, 127.0, 37.5)
                RETURNING id
                """, Long.class, code, code);
    }

    /** @return study id */
    private long report(long apartmentId, String studyStatus, boolean deleted, boolean canceled,
                        String visitedOn, String category, int cautionCount) {
        long study = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status, deleted_at, canceled_at)
                VALUES (?, ?, 'goal', 5, 'ai010', ?, CASE WHEN ? THEN now() END, CASE WHEN ? THEN now() END)
                RETURNING id
                """, Long.class, apartmentId, leader, studyStatus, deleted, canceled);
        long session = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at)
                VALUES (?, 'ENDED', (?::date + time '10:00') AT TIME ZONE 'Asia/Seoul') RETURNING id
                """, Long.class, study, visitedOn);
        jdbcTemplate.update("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage, result_json,
                                    completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', jsonb_build_object('categories', jsonb_build_array(
                    jsonb_build_object('category', ?::text, 'summary', '요약', 'positiveOpinionCount', 0,
                                       'cautionOpinionCount', ?::int, 'dataSufficient', true,
                                       'participantOpinions', jsonb_build_array()),
                    jsonb_build_object('category', '현장 총평', 'summary', '요약', 'positiveOpinionCount', 0,
                                       'cautionOpinionCount', 9, 'dataSufficient', true,
                                       'participantOpinions', jsonb_build_array())
                )), (?::date + time '18:00') AT TIME ZONE 'Asia/Seoul')
                """, study, apartmentId, session, category, cautionCount, visitedOn);
        return study;
    }
}
