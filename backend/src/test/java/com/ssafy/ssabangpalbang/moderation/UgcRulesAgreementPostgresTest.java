package com.ssafy.ssabangpalbang.moderation;

import com.ssafy.ssabangpalbang.community.dto.request.CommentCreateRequest;
import com.ssafy.ssabangpalbang.community.dto.request.PostCreateRequest;
import com.ssafy.ssabangpalbang.community.dto.request.PostListCondition;
import com.ssafy.ssabangpalbang.community.service.CommentCommandService;
import com.ssafy.ssabangpalbang.community.service.PostCommandService;
import com.ssafy.ssabangpalbang.community.service.PostQueryService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService.CURRENT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FE-012 완료 기준: 미동의 차단, 동의 뒤 작성, 개정 뒤 재동의, 중복 동의, 열람은 그대로, 탈퇴 파기. */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class UgcRulesAgreementPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test",
                false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId)
                        .asCompatibleSubstituteFor("postgres")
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
        registry.add(
                "spring.datasource.driver-class-name",
                () -> "org.postgresql.Driver"
        );
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add(
                "spring.kafka.bootstrap-servers",
                () -> "127.0.0.1:9092"
        );
    }

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired UgcRulesAgreementService ugcRulesAgreementService;
    @Autowired PostCommandService postCommandService;
    @Autowired CommentCommandService commentCommandService;
    @Autowired PostQueryService postQueryService;
    @Autowired MemberDataPurgeRepository memberDataPurgeRepository;

    private Long meId;
    private Long otherId;

    @BeforeEach
    void setUp() {
        for (String table : List.of(
                "ugc_rules_agreement", "content_report", "post_comment", "post", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        meId = insertMember("me@example.com", "나");
        otherId = insertMember("other@example.com", "남");
    }

    @Test
    void 동의하지_않은_회원은_글과_댓글을_저장하지_못하고_동의하면_쓸_수_있다() {
        Long otherPost = insertPost(otherId);

        assertAgreementRequired(() -> postCommandService.create(meId, newPost()));
        assertAgreementRequired(() -> commentCommandService.create(meId, otherPost, new CommentCreateRequest("댓글")));
        assertThat(countRows("post WHERE author_id = " + meId)).isZero();
        assertThat(countRows("post_comment")).isZero();

        ugcRulesAgreementService.agree(meId, CURRENT_VERSION);

        Long myPost = postCommandService.create(meId, newPost()).postId();
        commentCommandService.create(meId, otherPost, new CommentCreateRequest("댓글"));
        assertThat(myPost).isNotNull();
        assertThat(countRows("post_comment")).isEqualTo(1);
    }

    @Test
    void 동의하지_않아도_글_목록은_볼_수_있다() {
        Long otherPost = insertPost(otherId);

        assertThat(postQueryService.getPosts(meId, new PostListCondition(null, null, null, null, 20)).content())
                .extracting("postId")
                .containsExactly(otherPost);
    }

    @Test
    void 같은_버전에_다시_동의해도_행은_하나이고_처음_동의_시각이_남는다() {
        ugcRulesAgreementService.agree(meId, CURRENT_VERSION);
        Timestamp first = agreedAt(meId, CURRENT_VERSION);

        ugcRulesAgreementService.agree(meId, CURRENT_VERSION);

        assertThat(countRows("ugc_rules_agreement")).isEqualTo(1);
        assertThat(agreedAt(meId, CURRENT_VERSION)).isEqualTo(first);
        assertThat(ugcRulesAgreementService.getStatus(meId).agreed()).isTrue();
        assertThat(ugcRulesAgreementService.getStatus(otherId).agreed()).isFalse();
    }

    @Test
    void 이전_버전에만_동의한_회원은_규칙이_바뀌면_다시_동의해야_쓸_수_있다() {
        jdbcTemplate.update(
                "INSERT INTO ugc_rules_agreement (member_id, rules_version) VALUES (?, ?)",
                meId, CURRENT_VERSION - 1
        );

        assertThat(ugcRulesAgreementService.getStatus(meId).agreed()).isFalse();
        assertAgreementRequired(() -> postCommandService.create(meId, newPost()));

        ugcRulesAgreementService.agree(meId, CURRENT_VERSION);

        assertThat(postCommandService.create(meId, newPost()).postId()).isNotNull();
        assertThat(countRows("ugc_rules_agreement WHERE member_id = " + meId)).isEqualTo(2);
    }

    @Test
    void 탈퇴_파기하면_그_회원의_동의_기록만_지운다() {
        ugcRulesAgreementService.agree(meId, CURRENT_VERSION);
        ugcRulesAgreementService.agree(otherId, CURRENT_VERSION);

        memberDataPurgeRepository.deletePersonalData(meId, Instant.now());

        assertThat(jdbcTemplate.queryForList("SELECT member_id FROM ugc_rules_agreement", Long.class))
                .containsExactly(otherId);
    }

    private void assertAgreementRequired(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> {
                    BusinessException business = (BusinessException) exception;
                    assertThat(business.getErrorCode()).isEqualTo(ErrorCode.UGC_RULES_AGREEMENT_REQUIRED);
                    assertThat(business.getData()).isEqualTo(Map.of("currentVersion", CURRENT_VERSION));
                });
    }

    private static PostCreateRequest newPost() {
        return new PostCreateRequest("FREE", "제목", "본문", null, null);
    }

    private Timestamp agreedAt(Long memberId, int version) {
        return jdbcTemplate.queryForObject(
                "SELECT agreed_at FROM ugc_rules_agreement WHERE member_id = ? AND rules_version = ?",
                Timestamp.class, memberId, version
        );
    }

    private int countRows(String fromClause) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + fromClause, Integer.class);
    }

    private Long insertPost(Long authorId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '제목', '본문')
                RETURNING id
                """, Long.class, authorId);
    }

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }
}
