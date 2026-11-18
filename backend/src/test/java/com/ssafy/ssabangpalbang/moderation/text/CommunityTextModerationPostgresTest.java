package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.community.dto.request.CommentCreateRequest;
import com.ssafy.ssabangpalbang.community.dto.request.PostCreateRequest;
import com.ssafy.ssabangpalbang.community.dto.request.PostUpdateRequest;
import com.ssafy.ssabangpalbang.community.dto.response.PostCreateResponse;
import com.ssafy.ssabangpalbang.community.service.CommentCommandService;
import com.ssafy.ssabangpalbang.community.service.PostCommandService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BE-028 게시글·댓글 자동 점검을 실제 PostgreSQL(Flyway 전체)에서 검증한다. 문장·번호는 모두 지어낸 값이다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class CommunityTextModerationPostgresTest {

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
    @Autowired PostCommandService postCommandService;
    @Autowired CommentCommandService commentCommandService;

    private Long authorId;

    @BeforeEach
    void setUp() {
        for (String table : List.of(
                "ugc_rules_agreement", "content_report", "post_comment", "post_attachment", "post", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        authorId = jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES ('writer@example.com', 'hash', '글쓴이')
                RETURNING id
                """, Long.class);
        // FE-012: 작성 API는 이용 규칙 동의가 먼저다. 이 테스트는 동의한 회원의 금칙어 점검만 본다.
        jdbcTemplate.update(
                "INSERT INTO ugc_rules_agreement (member_id, rules_version) VALUES (?, ?)",
                authorId, UgcRulesAgreementService.CURRENT_VERSION
        );
    }

    @Test
    void 막아야_하는_글은_저장하지_않고_사유를_돌려준다() {
        assertThatThrownBy(() -> postCommandService.create(authorId, new PostCreateRequest(
                "FREE", "급매 문의", "010-1234-5678로 연락 주세요", null, List.of()
        )))
                .isInstanceOfSatisfying(BusinessException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.CONTENT_MODERATION_BLOCKED);
                    assertThat(exception.getData()).isEqualTo(Map.of("reasons", List.of("MOBILE_PHONE")));
                });

        assertThat(count("SELECT count(*) FROM post")).isZero();
        assertThat(count("SELECT count(*) FROM content_report")).isZero();
    }

    @Test
    void 검토_대상_글은_저장하고_자동_신고를_하나만_남긴다() {
        PostCreateResponse created = postCommandService.create(authorId, new PostCreateRequest(
                "FREE", "엘베", "ㅅㅂ 엘베 또 고장", null, List.of()
        ));
        Long postId = created.postId();

        PostUpdateRequest update = new PostUpdateRequest();
        update.setContent("관리사무소 진짜 씨발 일 안 하네요, 02-123-4567");
        postCommandService.update(authorId, postId, update);

        List<Map<String, Object>> reports = jdbcTemplate.queryForList("""
                SELECT reporter_id, target_type, target_id, target_owner_id, reason, source, status, snapshot, description
                FROM content_report
                """);
        assertThat(reports).hasSize(1);
        Map<String, Object> report = reports.get(0);
        assertThat(report.get("reporter_id")).isNull();
        assertThat(report.get("target_type")).isEqualTo("POST");
        assertThat(((Number) report.get("target_id")).longValue()).isEqualTo(postId);
        assertThat(((Number) report.get("target_owner_id")).longValue()).isEqualTo(authorId);
        assertThat(report.get("reason")).isEqualTo("ABUSE");
        assertThat(report.get("source")).isEqualTo("AUTO_MODERATION");
        assertThat(report.get("status")).isEqualTo("RECEIVED");
        assertThat(report.get("description")).isEqualTo("자동 점검: ABUSE,PRIVACY_REVIEW");
        assertThat((String) report.get("snapshot")).startsWith("엘베\n\n관리사무소");
        assertThat(count("SELECT count(*) FROM post WHERE status = 'ACTIVE'")).isEqualTo(1);
    }

    @Test
    void 처리된_자동_신고가_있으면_다시_걸릴_때_새로_접수한다() {
        PostCreateResponse created = postCommandService.create(authorId, new PostCreateRequest(
                "FREE", "엘베", "ㅅㅂ 엘베 또 고장", null, List.of()
        ));
        jdbcTemplate.update("UPDATE content_report SET status = 'DISMISSED'");

        PostUpdateRequest update = new PostUpdateRequest();
        update.setContent("ㅅㅂ 오늘도 고장");
        postCommandService.update(authorId, created.postId(), update);

        assertThat(count("SELECT count(*) FROM content_report WHERE status = 'RECEIVED'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM content_report")).isEqualTo(2);
    }

    @Test
    void 댓글도_같은_기준으로_점검한다() {
        Long postId = postCommandService.create(authorId, new PostCreateRequest(
                "FREE", "주차", "주차 질문입니다", null, List.of()
        )).postId();

        assertThatThrownBy(() -> commentCommandService.create(authorId, postId,
                new CommentCreateRequest("오픈채팅 open.kakao.com/o/sAbCdEf")))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.CONTENT_MODERATION_BLOCKED));
        commentCommandService.create(authorId, postId, new CommentCreateRequest("미친놈이 또 이중주차"));

        assertThat(count("SELECT count(*) FROM post_comment")).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM content_report
                WHERE target_type = 'COMMENT' AND source = 'AUTO_MODERATION' AND reason = 'ABUSE'
                """)).isEqualTo(1);
    }

    @Test
    void 운영자가_검토_중인_자동_신고는_다시_걸려도_증거를_바꾸지_않는다() {
        PostCreateResponse created = postCommandService.create(authorId, new PostCreateRequest(
                "FREE", "엘베", "ㅅㅂ 엘베 또 고장", null, List.of()
        ));
        jdbcTemplate.update("UPDATE content_report SET status = 'IN_REVIEW'");

        PostUpdateRequest update = new PostUpdateRequest();
        update.setContent("ㅅㅂ 다른 내용으로 고침");
        postCommandService.update(authorId, created.postId(), update);

        assertThat(count("SELECT count(*) FROM content_report")).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT snapshot FROM content_report", String.class))
                .isEqualTo("엘베\n\nㅅㅂ 엘베 또 고장");
    }

    @Test
    void 자동_신고에는_신고자를_넣을_수_없다() {
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO content_report (reporter_id, target_type, target_id, reason, source)
                VALUES (?, 'POST', 1, 'ABUSE', 'AUTO_MODERATION')
                """, authorId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private long count(String sql) {
        return jdbcTemplate.queryForObject(sql, Long.class);
    }
}
