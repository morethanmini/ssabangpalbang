package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotSourceReferenceRepository;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import com.ssafy.ssabangpalbang.report.repository.ReportDetailQueryRepository;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-001 서버 출처 검증: 챗봇이 리포트를 출처로 보여 주는 조건이 리포트 상세 API의 실제 열람 조건
 * ({@link ReportDetailQueryRepository#findDetail}의 DONE + source_valid)과 같은지 실제 PostgreSQL로 대조한다.
 * 공개본 여부(게시·철회)는 두 쪽 모두 조건이 아니다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class ChatbotSourceReportAccessPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse(new ImageFromDockerfile("ssabangpalbang-postgres-test", false)
                            .withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile")).get())
                    .asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("ssabangpalbang_test").withUsername("test").withPassword("test");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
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

    @Autowired private ChatbotSourceReferenceRepository sourceReferenceRepository;
    @Autowired private ReportDetailQueryRepository reportDetailQueryRepository;
    @Autowired private JdbcTemplate jdbc;

    private Long leaderId;
    private Long viewerId;

    @Test
    void 챗봇_리포트_출처_조건은_리포트_상세_열람_조건과_같다() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        leaderId = member("leader-" + suffix);
        viewerId = member("viewer-" + suffix); // 어느 스터디에도 참여하지 않은 회원
        Long apartment = apartment("A-" + suffix);
        Long otherApartment = apartment("B-" + suffix);

        Map<String, Long> reports = new LinkedHashMap<>();
        reports.put("정상 완료", report(apartment, apartment, "DONE"));
        reports.put("진행 중", report(apartment, apartment, "IN_PROGRESS"));
        reports.put("다른 단지", report(otherApartment, otherApartment, "DONE"));
        reports.put("스터디·리포트 단지 불일치", report(otherApartment, apartment, "DONE"));
        Long canceled = report(apartment, apartment, "DONE");
        jdbc.update("UPDATE study SET status = 'CANCELED', canceled_at = now() WHERE id = (SELECT study_id FROM report WHERE id = ?)", canceled);
        reports.put("취소된 스터디", canceled);
        Long deleted = report(apartment, apartment, "DONE");
        jdbc.update("UPDATE study SET deleted_at = now() WHERE id = (SELECT study_id FROM report WHERE id = ?)", deleted);
        reports.put("삭제된 스터디", deleted);
        Long withdrawn = report(apartment, apartment, "DONE");
        jdbc.update("""
                INSERT INTO report_publication (report_id, version, status, content_json, published_by,
                                                withdrawn_at, withdrawn_by, withdraw_reason)
                VALUES (?, 1, 'WITHDRAWN', '{}'::jsonb, ?, now(), ?, 'LEADER')
                """, withdrawn, leaderId, leaderId);
        reports.put("공개본 철회(리포트 자체는 완료)", withdrawn);

        Set<Long> chatbotVisible = sourceReferenceRepository.findDoneReportIds(apartment, List.copyOf(reports.values()));
        Set<Long> detailViewable = reports.values().stream()
                .filter(id -> reportDetailQueryRepository.findDetail(viewerId, id)
                        .filter(row -> row.sourceValid() && row.status() == ReportStatus.DONE)
                        .filter(row -> apartmentOf(id).equals(apartment))
                        .isPresent())
                .collect(Collectors.toSet());

        assertThat(chatbotVisible)
                .as("챗봇 출처(대화 단지 기준)와 리포트 상세 열람 가능 여부가 같아야 한다: %s", reports)
                .isEqualTo(detailViewable);
        assertThat(chatbotVisible).containsExactlyInAnyOrder(reports.get("정상 완료"), withdrawn);
    }

    private Long member(String key) {
        return jdbc.queryForObject("INSERT INTO member (email, password_hash, nickname, status) "
                + "VALUES (?, 'hash', ?, 'ACTIVE') RETURNING id", Long.class, key + "@example.com", key.substring(0, 12));
    }

    private Long apartment(String code) {
        return jdbc.queryForObject("INSERT INTO apartment (complex_code, name, longitude, latitude) "
                + "VALUES (?, '테스트 아파트', 127.0, 37.0) RETURNING id", Long.class, code);
    }

    /** 스터디 단지와 리포트 단지를 따로 정할 수 있다(불일치 행을 만들기 위해). */
    private Long report(Long studyApartment, Long reportApartment, String status) {
        Long studyId = jdbc.queryForObject("INSERT INTO study (apartment_id, leader_id, goal, capacity) "
                + "VALUES (?, ?, '목표', 4) RETURNING id", Long.class, studyApartment, leaderId);
        Long sessionId = jdbc.queryForObject("INSERT INTO field_session (study_id, status) VALUES (?, 'ENDED') RETURNING id",
                Long.class, studyId);
        return jdbc.queryForObject("INSERT INTO report (study_id, apartment_id, field_session_id, status) "
                + "VALUES (?, ?, ?, ?) RETURNING id", Long.class, studyId, reportApartment, sessionId, status);
    }

    private Long apartmentOf(Long reportId) {
        return jdbc.queryForObject("SELECT apartment_id FROM report WHERE id = ?", Long.class, reportId);
    }
}
