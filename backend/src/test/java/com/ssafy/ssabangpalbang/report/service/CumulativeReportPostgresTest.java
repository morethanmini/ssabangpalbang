package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.report.dto.response.CumulativeReportResponse;
import com.ssafy.ssabangpalbang.report.repository.CumulativeReportQueryRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AI-011(S15P31F104-49) 누적 리포트의 원본 선택을 실제 PostgreSQL(Flyway 전체)에서 검증한다. 값은 모두 지어낸 것이다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class CumulativeReportPostgresTest {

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
    @Autowired CumulativeReportService service;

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
        apartment = apartment("AI011-A");
        otherApartment = apartment("AI011-B");
    }

    @Test
    void 같은_단지의_열람_가능한_리포트만_방문일별로_합친다() {
        long older = report(apartment, "COMPLETED", false, false, "2026-09-01", "주차환경", 0, 2);
        long newer = report(apartment, "COMPLETED", false, false, "2026-10-20", "주차·차량", 1, 0);
        report(apartment, "CANCELED", false, true, "2026-10-22", "주차·차량", 0, 5);
        report(apartment, "COMPLETED", true, false, "2026-10-23", "주차·차량", 0, 5);
        report(apartment, "CANCELED", false, false, "2026-10-24", "주차·차량", 0, 5);
        report(otherApartment, "COMPLETED", false, false, "2026-10-25", "주차·차량", 0, 5);

        CumulativeReportResponse result = service.getCumulative(leader, apartment);

        assertThat(result.visitCount()).isEqualTo(2);
        assertThat(result.visits()).extracting(CumulativeReportResponse.Visit::reportId)
                .containsExactly(newer, older);
        assertThat(result.firstVisitedOn()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(result.categories()).extracting(CumulativeReportResponse.Category::category)
                .containsExactly("주차·차량");
        CumulativeReportResponse.Category parking = result.categories().get(0);
        assertThat(parking.recentChange()).isEqualTo("IMPROVED");
        assertThat(parking.signals()).contains("CONFLICTING");
        assertThat(parking.entries()).extracting(CumulativeReportResponse.Entry::visitedOn)
                .containsExactly(LocalDate.of(2026, 10, 20), LocalDate.of(2026, 9, 1));
    }

    @Test
    void 원본이_다시_생성_중이면_빠지고_다시_완료되면_출처_버전이_바뀐다() {
        long older = report(apartment, "COMPLETED", false, false, "2026-09-01", "주차·차량", 0, 2);
        long newer = report(apartment, "COMPLETED", false, false, "2026-10-20", "주차·차량", 1, 0);
        CumulativeReportResponse before = service.getCumulative(leader, apartment);

        jdbcTemplate.update("""
                UPDATE report SET status = 'PENDING', progress_stage = 'RECORD_COLLECTION', result_json = NULL,
                                  completed_at = NULL
                WHERE id = ?
                """, newer);
        CumulativeReportResponse retrying = service.getCumulative(leader, apartment);

        assertThat(retrying.visits()).extracting(CumulativeReportResponse.Visit::reportId).containsExactly(older);
        assertThat(retrying.sourceVersion()).isNotEqualTo(before.sourceVersion());
        assertThat(retrying.categories().get(0).recentChange()).isNull();
        assertThat(before.refreshingSourceCount()).isZero();
        assertThat(retrying.refreshingSourceCount()).isEqualTo(1);

        jdbcTemplate.update("""
                UPDATE report SET status = 'DONE', progress_stage = 'COMPLETED',
                                  result_json = (SELECT result_json FROM report WHERE id = ?),
                                  completed_at = now()
                WHERE id = ?
                """, older, newer);
        CumulativeReportResponse regenerated = service.getCumulative(leader, apartment);

        assertThat(regenerated.visits()).extracting(CumulativeReportResponse.Visit::reportId)
                .containsExactly(newer, older);
        assertThat(regenerated.sourceVersion())
                .isNotEqualTo(before.sourceVersion())
                .isNotEqualTo(retrying.sourceVersion());
        assertThat(regenerated.accessScope()).isEqualTo("ACTIVE_MEMBER");
        assertThat(regenerated.refreshingSourceCount()).isZero();
    }

    @Test
    void 최근_10개_리포트까지만_합친다() {
        for (int day = 1; day <= 12; day++) {
            report(apartment, "COMPLETED", false, false, "2026-10-%02d".formatted(day), "교통 접근", 1, 0);
        }

        CumulativeReportResponse result = service.getCumulative(leader, apartment);

        assertThat(result.visitCount()).isEqualTo(CumulativeReportQueryRepository.RECENT_REPORT_LIMIT);
        assertThat(result.firstVisitedOn()).isEqualTo(LocalDate.of(2026, 10, 3));
    }

    @Test
    void 리포트가_없으면_빈_누적본이고_없는_단지는_예외다() {
        assertThat(service.getCumulative(leader, apartment).visitCount()).isZero();
        assertThatThrownBy(() -> service.getCumulative(leader, otherApartment + 1000))
                .isInstanceOf(BusinessException.class);
    }

    private long apartment(String code) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude) VALUES (?, ?, 127.0, 37.5)
                RETURNING id
                """, Long.class, code, code);
    }

    /** @return report id */
    private long report(long apartmentId, String studyStatus, boolean deleted, boolean canceled,
                        String visitedOn, String category, int positiveCount, int cautionCount) {
        long study = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status, deleted_at, canceled_at)
                VALUES (?, ?, 'goal', 5, 'ai011', ?, CASE WHEN ? THEN now() END, CASE WHEN ? THEN now() END)
                RETURNING id
                """, Long.class, apartmentId, leader, studyStatus, deleted, canceled);
        long session = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at)
                VALUES (?, 'ENDED', (?::date + time '10:00') AT TIME ZONE 'Asia/Seoul') RETURNING id
                """, Long.class, study, visitedOn);
        return jdbcTemplate.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage, result_json,
                                    completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', jsonb_build_object(
                    'title', '제목', 'summary', '요약',
                    'categories', jsonb_build_array(
                        jsonb_build_object('category', ?::text, 'summary', '분야 요약',
                                           'positiveOpinionCount', ?::int, 'cautionOpinionCount', ?::int,
                                           'dataSufficient', true, 'participantOpinions', jsonb_build_array()),
                        jsonb_build_object('category', '현장 총평', 'summary', '총평', 'positiveOpinionCount', 0,
                                           'cautionOpinionCount', 9, 'dataSufficient', true,
                                           'participantOpinions', jsonb_build_array())
                )), (?::date + time '18:00') AT TIME ZONE 'Asia/Seoul')
                RETURNING id
                """, Long.class, study, apartmentId, session, category, positiveCount, cautionCount, visitedOn);
    }
}
