package com.ssafy.ssabangpalbang.community.repository;

import com.ssafy.ssabangpalbang.community.repository.projection.PostListCardRow;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-013(S15P31F104-37) 원본 스터디가 삭제·취소된 자동 리포트 글을 커뮤니티 경로에서 숨기는 조건을 실제 PostgreSQL에서 검증한다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class AutoReportPostVisibilityPostgresTest {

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
    @Autowired PostQueryRepository postQueryRepository;
    @Autowired CommentQueryRepository commentQueryRepository;

    @BeforeEach
    void setUp() {
        for (String table : List.of(
                "post_comment", "post_attachment", "post", "report", "field_session", "study_member", "study",
                "apartment", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
    }

    @Test
    void 원본_스터디가_삭제되거나_취소된_자동_리포트_글은_목록_상세_댓글_경로에서_숨긴다() {
        long leader = jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname) VALUES ('leader@example.com', 'hash', '스터디장')
                RETURNING id
                """, Long.class);
        long apartment = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE013', 'BE013 단지', 127.0, 37.5) RETURNING id
                """, Long.class);
        long valid = autoPost(leader, apartment, "COMPLETED", false, false);
        long deleted = autoPost(leader, apartment, "COMPLETED", true, false);
        long canceled = autoPost(leader, apartment, "CANCELED", false, true);

        assertThat(postQueryRepository.findVisibleDetail(valid)).isPresent();
        assertThat(postQueryRepository.findVisibleDetail(deleted)).isEmpty();
        assertThat(postQueryRepository.findVisibleDetail(canceled)).isEmpty();
        assertThat(postQueryRepository.findListCards(List.of(valid, deleted, canceled)))
                .extracting(PostListCardRow::postId)
                .containsExactly(valid);
        assertThat(commentQueryRepository.findVisiblePostContext(valid)).isPresent();
        assertThat(commentQueryRepository.findVisiblePostContext(deleted)).isEmpty();
        assertThat(commentQueryRepository.findVisiblePostContext(canceled)).isEmpty();
        assertThat(postQueryRepository.isVisible(valid)).isTrue();
        assertThat(postQueryRepository.isVisible(canceled)).isFalse();
        assertThat(commentQueryRepository.findPostMetrics(valid, leader)).hasValueSatisfying(metrics ->
                assertThat(metrics.postAvailable()).isTrue());
        assertThat(commentQueryRepository.findPostMetrics(deleted, leader)).hasValueSatisfying(metrics ->
                assertThat(metrics.postAvailable()).isFalse());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM post WHERE status = 'ACTIVE' AND deleted_at IS NULL", Long.class))
                .as("글 행은 바꾸지 않는다")
                .isEqualTo(3L);
    }

    private long autoPost(long leader, long apartment, String studyStatus, boolean deleted, boolean canceled) {
        long study = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status, deleted_at, canceled_at)
                VALUES (?, ?, 'goal', 5, 'be013', ?, CASE WHEN ? THEN now() END, CASE WHEN ? THEN now() END)
                RETURNING id
                """, Long.class, apartment, leader, studyStatus, deleted, canceled);
        long session = jdbcTemplate.queryForObject(
                "INSERT INTO field_session (study_id, status) VALUES (?, 'ENDED') RETURNING id", Long.class, study);
        long report = jdbcTemplate.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage, completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', now()) RETURNING id
                """, Long.class, study, apartment, session);
        return jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content, status, is_auto_report, report_id, apartment_id,
                                  view_count, created_at, updated_at)
                VALUES ('INFORMATION', NULL, '자동 리포트', '요약', 'ACTIVE', TRUE, ?, ?, 0, now(), now())
                RETURNING id
                """, Long.class, report, apartment);
    }
}
