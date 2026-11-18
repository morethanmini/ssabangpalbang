package com.ssafy.ssabangpalbang.moderation;

import com.ssafy.ssabangpalbang.community.dto.request.PostListCondition;
import com.ssafy.ssabangpalbang.community.dto.response.PostListItemResponse;
import com.ssafy.ssabangpalbang.community.service.CommentCommandService;
import com.ssafy.ssabangpalbang.community.service.CommentQueryService;
import com.ssafy.ssabangpalbang.community.service.PostQueryService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.member.service.MemberFollowService;
import com.ssafy.ssabangpalbang.moderation.dto.response.BlockedMemberListResponse;
import com.ssafy.ssabangpalbang.moderation.service.MemberBlockService;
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
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class MemberBlockPostgresTest {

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
    @Autowired MemberBlockService memberBlockService;
    @Autowired MemberDataPurgeRepository memberDataPurgeRepository;
    @Autowired MemberFollowService memberFollowService;
    @Autowired PostQueryService postQueryService;
    @Autowired CommentQueryService commentQueryService;
    @Autowired CommentCommandService commentCommandService;

    private Long meId;
    private Long aId;
    private Long bId;
    private Long cId;

    @BeforeEach
    void setUp() {
        for (String table : List.of(
                "member_block", "follow", "notification", "post_comment", "post", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        meId = insertMember("me@example.com", "나");
        aId = insertMember("a@example.com", "가");
        bId = insertMember("b@example.com", "나나");
        cId = insertMember("c@example.com", "다");
    }

    @Test
    void 같은_회원을_다시_차단하면_행을_새로_만들지_않고_해제도_멱등하다() {
        assertThat(memberBlockService.block(meId, aId)).isTrue();
        assertThat(memberBlockService.block(meId, aId)).isFalse();
        assertThat(count()).isEqualTo(1);

        assertThat(memberBlockService.unblock(meId, aId)).isTrue();
        assertThat(memberBlockService.unblock(meId, aId)).isFalse();
        assertThat(count()).isZero();
    }

    @Test
    void 본인_차단은_서비스와_DB_제약_모두_거부한다() {
        assertThatThrownBy(() -> memberBlockService.block(meId, meId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_SELF_BLOCK_NOT_ALLOWED);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO member_block (blocker_id, blocked_id) VALUES (?, ?)", meId, meId
        )).hasMessageContaining("ck_member_block_not_self");
    }

    @Test
    void 없거나_탈퇴한_회원은_차단할_수_없다() {
        jdbcTemplate.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", aId);

        assertThatThrownBy(() -> memberBlockService.block(meId, aId))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        assertThatThrownBy(() -> memberBlockService.block(meId, 999_999L))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
    }

    @Test
    void 목록은_최근_차단순_커서로_넘기고_탈퇴_유예_회원은_빼고_남의_차단은_섞지_않는다() {
        memberBlockService.block(meId, aId);
        memberBlockService.block(meId, bId);
        memberBlockService.block(meId, cId);
        memberBlockService.block(aId, meId);
        jdbcTemplate.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", bId);

        BlockedMemberListResponse first = memberBlockService.getBlocks(meId, null, 1);
        assertThat(first.content()).extracting("memberId").containsExactly(cId);
        assertThat(first.hasNext()).isTrue();

        BlockedMemberListResponse second = memberBlockService.getBlocks(meId, first.nextCursor(), 1);
        assertThat(second.content()).extracting("memberId").containsExactly(aId);
        assertThat(second.hasNext()).isFalse();
        assertThat(second.nextCursor()).isNull();
        assertThat(second.content().get(0).nickname()).isEqualTo("가");
        assertThat(second.content().get(0).blockedAt()).isNotNull();
    }

    @Test
    void 탈퇴_파기하면_차단한_쪽과_당한_쪽_관계를_모두_지운다() {
        memberBlockService.block(meId, aId);
        memberBlockService.block(aId, meId);
        memberBlockService.block(bId, cId);

        memberDataPurgeRepository.deletePersonalData(meId, Instant.now());

        assertThat(jdbcTemplate.queryForList(
                "SELECT blocker_id FROM member_block", Long.class
        )).isEqualTo(List.of(bId));
    }

    @Test
    void 차단하면_양방향_팔로우가_끊기고_차단_중엔_어느_쪽도_다시_팔로우할_수_없다() {
        jdbcTemplate.update("INSERT INTO follow (follower_id, following_id) VALUES (?, ?)", meId, aId);
        jdbcTemplate.update("INSERT INTO follow (follower_id, following_id) VALUES (?, ?)", aId, meId);

        memberBlockService.block(meId, aId);

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM follow", Integer.class)).isZero();
        assertThatThrownBy(() -> memberFollowService.follow(meId, aId))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_BLOCKED_RELATION);
        assertThatThrownBy(() -> memberFollowService.follow(aId, meId))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_BLOCKED_RELATION);

        memberBlockService.unblock(meId, aId);
        memberFollowService.follow(aId, meId);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM follow", Integer.class)).isEqualTo(1);
    }

    @Test
    void 차단한_작성자의_글은_나에게만_목록에서_빠지고_상세는_404이며_조회수도_오르지_않는다() {
        Long blockedPost = insertPost(aId);
        Long otherPost = insertPost(bId);
        memberBlockService.block(meId, aId);

        assertThat(postQueryService.getPosts(meId, new PostListCondition(null, null, null, null, 20))
                .content())
                .extracting(PostListItemResponse::postId)
                .containsExactly(otherPost);
        assertThat(postQueryService.getPosts(bId, new PostListCondition(null, null, null, null, 20))
                .content())
                .extracting(PostListItemResponse::postId)
                .containsExactly(otherPost, blockedPost);

        assertThatThrownBy(() -> postQueryService.getDetail(meId, blockedPost))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.POST_NOT_FOUND);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT view_count FROM post WHERE id = ?", Long.class, blockedPost
        )).isZero();
        assertThat(postQueryService.getDetail(bId, blockedPost).postId()).isEqualTo(blockedPost);
    }

    @Test
    void 글_카드_상세_댓글_삭제_응답의_댓글_수는_댓글_목록처럼_내가_차단한_작성자_댓글을_뺀다() {
        Long postId = insertPost(cId);
        Long myComment = insertComment(postId, meId);
        insertComment(postId, aId);
        insertComment(postId, bId);
        memberBlockService.block(meId, aId);

        assertThat(commentQueryService.getComments(meId, postId, null).totalCount()).isEqualTo(2);
        assertThat(postQueryService.getPosts(meId, new PostListCondition(null, null, null, null, 20))
                .content())
                .extracting(PostListItemResponse::commentCount)
                .containsExactly(2L);
        assertThat(postQueryService.getDetail(meId, postId).commentCount()).isEqualTo(2);
        assertThat(postQueryService.getDetail(cId, postId).commentCount())
                .as("차단하지 않은 회원은 전체 댓글 수")
                .isEqualTo(3);

        assertThat(commentCommandService.delete(meId, myComment).postMetrics().commentCount())
                .isEqualTo(1);
        assertThat(commentQueryService.getComments(meId, postId, null).totalCount()).isEqualTo(1);
    }

    private Long insertComment(Long postId, Long authorId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post_comment (post_id, author_id, content)
                VALUES (?, ?, '댓글')
                RETURNING id
                """, Long.class, postId, authorId);
    }

    private Long insertPost(Long authorId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '제목', '본문')
                RETURNING id
                """, Long.class, authorId);
    }

    private int count() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM member_block", Integer.class);
    }

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }
}
