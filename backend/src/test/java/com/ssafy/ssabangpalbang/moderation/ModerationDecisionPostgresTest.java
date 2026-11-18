package com.ssafy.ssabangpalbang.moderation;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartmentreview.service.ApartmentReviewService;
import com.ssafy.ssabangpalbang.community.dto.request.CommentUpdateRequest;
import com.ssafy.ssabangpalbang.community.dto.request.PostCreateRequest;
import com.ssafy.ssabangpalbang.community.service.CommentCommandService;
import com.ssafy.ssabangpalbang.community.service.CommentQueryService;
import com.ssafy.ssabangpalbang.community.service.PostCommandService;
import com.ssafy.ssabangpalbang.community.service.PostQueryService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.MediaService;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationResult;
import com.ssafy.ssabangpalbang.moderation.dto.request.ContentReportCreateRequest;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionReleaseRequest;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionRequest;
import com.ssafy.ssabangpalbang.moderation.dto.request.ModerationDecisionRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentState;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberSanctionResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.ModerationDecisionResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.MyMemberSanctionsResponse;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository;
import com.ssafy.ssabangpalbang.moderation.repository.MemberSanctionRepository;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportService;
import com.ssafy.ssabangpalbang.moderation.service.MemberSanctionService;
import com.ssafy.ssabangpalbang.moderation.service.ModerationDecisionService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BE-022·BE-027 신고 판정·콘텐츠 조치·회원 제재와 V105·V108 테이블을 실제 PostgreSQL에서 확인한다. */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class ModerationDecisionPostgresTest {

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
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired ModerationDecisionService decisionService;
    @Autowired MemberSanctionService sanctionService;
    @Autowired PostQueryService postQueryService;
    @Autowired ApartmentReviewService apartmentReviewService;
    @Autowired MemberDataPurgeRepository memberDataPurgeRepository;
    @Autowired MemberSanctionRepository sanctionRepository;
    @Autowired PostCommandService postCommandService;
    @Autowired CommentQueryService commentQueryService;
    @Autowired CommentCommandService commentCommandService;
    @Autowired MediaService mediaService;
    @Autowired AdminModerationQueryService adminQueryService;
    @Autowired ContentReportService contentReportService;

    private Long authorId;
    private Long reporterId;
    private Long otherReporterId;
    private Long apartmentId;
    private Long studyId;
    private AdminPrincipal community;
    private AdminPrincipal review;
    private AdminPrincipal aiOps;

    @BeforeEach
    void setUp() {
        for (String table : List.of(
                "notification", "content_report", "member_sanction", "moderation_decision",
                "admin_audit_log", "admin_account_permission", "admin_account",
                "apartment_review", "chat_message", "file_meta", "post_comment", "post",
                "report_publication", "report_publication_text_override", "report", "field_session",
                "study_member", "study", "apartment", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        authorId = insertMember("author@example.com", "작성자");
        reporterId = insertMember("reporter@example.com", "신고자");
        otherReporterId = insertMember("other@example.com", "다른신고자");
        apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE022', '판정 테스트 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '판정 스터디', '검증', 4, 'IN_PROGRESS')
                RETURNING id
                """, Long.class, apartmentId, authorId);
        Long adminId = jdbcTemplate.queryForObject("""
                INSERT INTO admin_account (login_id, password_hash, name)
                VALUES ('moderator', 'hash', '운영자')
                RETURNING id
                """, Long.class);
        community = new AdminPrincipal(adminId, "moderator", "운영자", Set.of(AdminPermission.COMMUNITY));
        review = new AdminPrincipal(adminId, "moderator", "운영자", Set.of(AdminPermission.REVIEW));
        aiOps = new AdminPrincipal(adminId, "moderator", "운영자", Set.of(AdminPermission.AI_OPS));
    }

    @Test
    void 글_숨김_판정은_열린_신고를_닫고_앱에서_빼며_신고자와_작성자에게_알리고_숨김을_되돌릴_수_있다() {
        Long postId = insertPost();
        insertReport(reporterId, "POST", postId, "RECEIVED");
        insertReport(otherReporterId, "POST", postId, "IN_REVIEW");
        Long oldReport = insertReport(insertMember("old@example.com", "예전신고자"), "POST", postId, "DISMISSED");

        ModerationDecisionResponse decision = decisionService.decide(community, AdminPermission.COMMUNITY,
                ContentReportTargetType.POST, postId, request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, "다른 회원 비방"));

        assertThat(decision.closedReportCount()).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM post WHERE id = ?", String.class, postId))
                .isEqualTo("HIDDEN");
        assertBusiness(() -> postQueryService.getDetail(reporterId, postId), ErrorCode.POST_NOT_FOUND);
        assertThat(jdbcTemplate.queryForList(
                "SELECT status FROM content_report WHERE decision_id = ? ORDER BY id", String.class, decision.decisionId()))
                .containsExactly("ACTIONED", "ACTIONED");
        assertThat(jdbcTemplate.queryForMap("SELECT status, decision_id FROM content_report WHERE id = ?", oldReport))
                .containsEntry("status", "DISMISSED").containsEntry("decision_id", null);
        assertThat(jdbcTemplate.queryForMap("""
                SELECT result, content_action, reason_code, public_reason, report_count, admin_login_id
                FROM moderation_decision WHERE id = ?
                """, decision.decisionId())).containsAllEntriesOf(Map.of(
                "result", "ACTIONED", "content_action", "HIDE", "reason_code", "ABUSE",
                "public_reason", "다른 회원 비방", "report_count", 2, "admin_login_id", "moderator"));

        assertThat(notifications(reporterId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("category", "SYSTEM").containsEntry("type", "REPORT_RESULT");
            assertThat((String) row.get("body")).contains("조치를 했어요");
        });
        assertThat(notifications(otherReporterId)).hasSize(1);
        assertThat(notifications(authorId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("type", "CONTENT_ACTION").containsEntry("actor_id", null);
            assertThat((String) row.get("body"))
                    .contains("숨겼어요", "사유: 욕설·비방 - 다른 회원 비방", "14일")
                    .doesNotContain("신고자", "설명");
        });

        ModerationDecisionResponse restored = decisionService.decide(community, AdminPermission.COMMUNITY,
                ContentReportTargetType.POST, postId,
                new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, "이의 인용"));

        assertThat(restored.closedReportCount()).isZero();
        assertThat(postQueryService.getDetail(reporterId, postId).postId()).isEqualTo(postId);
        assertThat(notifications(authorId)).extracting(row -> row.get("title"))
                .containsExactly("게시글 운영 조치 안내", "게시글 다시 공개 안내");
        assertThat(notifications(reporterId)).hasSize(1);
        assertBusiness(() -> decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.POST, postId,
                        new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, null)),
                ErrorCode.MODERATION_CONTENT_STATE_CONFLICT);
    }

    @Test
    void 숨긴_글과_댓글은_신고할_수_없고_복구_판정은_그_사이_들어온_열린_신고를_닫지_않는다() {
        Long postId = insertPost();
        Long commentId = insertComment(insertPost(), "숨길 댓글");
        insertReport(reporterId, "POST", postId, "RECEIVED");
        insertReport(reporterId, "COMMENT", commentId, "RECEIVED");
        decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.POST, postId,
                request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, null));
        decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.COMMENT, commentId,
                request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, null));

        assertBusiness(() -> contentReportService.create(otherReporterId,
                new ContentReportCreateRequest(ContentReportTargetType.POST, postId, null, ContentReportReason.ABUSE, null)),
                ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND);
        assertBusiness(() -> contentReportService.create(otherReporterId,
                new ContentReportCreateRequest(ContentReportTargetType.COMMENT, commentId, null, ContentReportReason.ABUSE, null)),
                ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND);

        // 숨긴 뒤 직접 들어온 열린 신고(과거 데이터·경쟁 조건)는 복구 판정이 닫지 않고 다음 판정이 처리한다.
        Long lateReport = insertReport(otherReporterId, "POST", postId, "RECEIVED");
        ModerationDecisionResponse restored = decisionService.decide(community, AdminPermission.COMMUNITY,
                ContentReportTargetType.POST, postId,
                new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, null));

        assertThat(restored.closedReportCount()).isZero();
        assertThat(jdbcTemplate.queryForMap("SELECT status, decision_id FROM content_report WHERE id = ?", lateReport))
                .containsEntry("status", "RECEIVED").containsEntry("decision_id", null);
        assertThat(notifications(otherReporterId)).isEmpty();

        ModerationDecisionResponse dismissed = decisionService.decide(community, AdminPermission.COMMUNITY,
                ContentReportTargetType.POST, postId,
                new ModerationDecisionRequest(ModerationResult.DISMISSED, ModerationContentAction.NONE, null, null, "위반 아님"));
        assertThat(dismissed.closedReportCount()).isEqualTo(1);
        assertThat(notifications(otherReporterId)).hasSize(1);
    }

    @Test
    void 아파트_리뷰_숨김은_집계에서_빠지고_복구하면_다시_들어간다() {
        Long reviewId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment_review (apartment_id, member_id, rating, content, experience_type)
                VALUES (?, ?, 4.5, '리뷰', 'RESIDENT')
                RETURNING id
                """, Long.class, apartmentId, authorId);
        insertReport(reporterId, "APARTMENT_REVIEW", reviewId, "RECEIVED");
        assertThat(apartmentReviewService.summarize(apartmentId, null).reviewCount()).isEqualTo(1);

        decisionService.decide(review, AdminPermission.REVIEW, ContentReportTargetType.APARTMENT_REVIEW, reviewId,
                request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, null));

        assertThat(apartmentReviewService.summarize(apartmentId, null).reviewCount()).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM apartment_review WHERE id = ?", String.class, reviewId))
                .isEqualTo("HIDDEN");

        decisionService.decide(review, AdminPermission.REVIEW, ContentReportTargetType.APARTMENT_REVIEW, reviewId,
                new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, null));

        assertThat(apartmentReviewService.summarize(apartmentId, null).reviewCount()).isEqualTo(1);
    }

    @Test
    void 동시에_판정하면_한_명만_성공하고_다른_한_명은_409다() throws Exception {
        Long postId = insertPost();
        insertReport(reporterId, "POST", postId, "RECEIVED");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Object> outcomes = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    outcomes.add(decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.POST,
                            postId, request(ModerationResult.ACTIONED, ModerationContentAction.DELETE, null)));
                } catch (BusinessException exception) {
                    outcomes.add(exception.getErrorCode());
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();

        assertThat(outcomes).hasSize(2);
        assertThat(outcomes).filteredOn(ModerationDecisionResponse.class::isInstance).hasSize(1);
        assertThat(outcomes).contains(ErrorCode.CONTENT_REPORT_ALREADY_DECIDED);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM moderation_decision", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT deleted_at IS NOT NULL FROM post WHERE id = ?", Boolean.class, postId))
                .isTrue();
    }

    @Test
    void 기각하면_콘텐츠는_그대로이고_신고자에게만_결과를_알린다() {
        Long postId = insertPost();
        Long commentId = jdbcTemplate.queryForObject("""
                INSERT INTO post_comment (post_id, author_id, content) VALUES (?, ?, '댓글') RETURNING id
                """, Long.class, postId, authorId);
        insertReport(reporterId, "COMMENT", commentId, "RECEIVED");

        decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.COMMENT, commentId,
                new ModerationDecisionRequest(ModerationResult.DISMISSED, ModerationContentAction.NONE, null, null, "위반 아님"));

        assertThat(jdbcTemplate.queryForObject("SELECT deleted_at IS NULL FROM post_comment WHERE id = ?", Boolean.class, commentId))
                .isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM content_report WHERE target_id = ?", String.class, commentId))
                .isEqualTo("DISMISSED");
        assertThat(notifications(reporterId)).singleElement()
                .satisfies(row -> assertThat((String) row.get("body")).contains("그대로 두었어요"));
        assertThat(notifications(authorId)).isEmpty();

        assertBusiness(() -> decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.COMMENT,
                commentId, request(ModerationResult.ACTIONED, ModerationContentAction.DELETE, null)),
                ErrorCode.CONTENT_REPORT_ALREADY_DECIDED);
        assertBusiness(() -> decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.COMMENT,
                9999L, request(ModerationResult.ACTIONED, ModerationContentAction.DELETE, null)),
                ErrorCode.CONTENT_REPORT_NOT_FOUND);
        assertBusiness(() -> decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.CHAT_MESSAGE,
                commentId, request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, null)),
                ErrorCode.MODERATION_ACTION_NOT_ALLOWED);
        assertBusiness(() -> decisionService.decide(review, AdminPermission.REVIEW, ContentReportTargetType.COMMENT,
                commentId, request(ModerationResult.ACTIONED, ModerationContentAction.DELETE, null)),
                ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void 채팅_삭제_판정은_메시지를_톰스톤으로_남기고_작성자가_이미_지웠으면_409다() {
        Long chatId = jdbcTemplate.queryForObject("""
                INSERT INTO chat_message (study_id, sender_id, message_type, content)
                VALUES (?, ?, 'TEXT', '괴롭힘') RETURNING id
                """, Long.class, studyId, authorId);
        Long goneChatId = jdbcTemplate.queryForObject("""
                INSERT INTO chat_message (study_id, sender_id, message_type, content, deleted_at)
                VALUES (?, ?, 'TEXT', '이미 지움', now()) RETURNING id
                """, Long.class, studyId, authorId);
        insertReport(reporterId, "CHAT_MESSAGE", chatId, "RECEIVED");
        insertReport(reporterId, "CHAT_MESSAGE", goneChatId, "RECEIVED");

        decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.CHAT_MESSAGE, chatId,
                request(ModerationResult.ACTIONED, ModerationContentAction.DELETE, null));

        assertThat(jdbcTemplate.queryForObject("SELECT deleted_at IS NOT NULL FROM chat_message WHERE id = ?", Boolean.class, chatId))
                .isTrue();
        assertBusiness(() -> decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.CHAT_MESSAGE,
                goneChatId, request(ModerationResult.ACTIONED, ModerationContentAction.DELETE, null)),
                ErrorCode.MODERATION_CONTENT_STATE_CONFLICT);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM content_report WHERE target_id = ?", String.class, goneChatId))
                .isEqualTo("RECEIVED");
    }

    @Test
    void 댓글_숨김은_목록과_댓글_수에서_빠지고_작성자도_고치거나_지울_수_없으며_복구하면_돌아온다() {
        Long postId = insertPost();
        Long hiddenId = insertComment(postId, "비방 댓글");
        Long keptId = insertComment(postId, "보통 댓글");
        insertReport(reporterId, "COMMENT", hiddenId, "RECEIVED");

        decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.COMMENT, hiddenId,
                request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, "다른 회원 비방"));

        assertThat(commentQueryService.getComments(reporterId, postId, null).content())
                .extracting(item -> item.commentId()).containsExactly(keptId);
        assertThat(commentQueryService.getComments(reporterId, postId, null).totalCount()).isEqualTo(1);
        assertThat(postQueryService.getDetail(reporterId, postId).commentCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT deleted_at IS NULL FROM post_comment WHERE id = ?", Boolean.class, hiddenId))
                .isTrue();
        assertBusiness(() -> commentCommandService.update(authorId, hiddenId, new CommentUpdateRequest("고친 댓글")),
                ErrorCode.COMMENT_NOT_FOUND);
        assertBusiness(() -> commentCommandService.delete(authorId, hiddenId), ErrorCode.COMMENT_NOT_FOUND);
        assertThat(notifications(authorId)).singleElement()
                .satisfies(row -> assertThat((String) row.get("body")).contains("작성하신 댓글 1건을 숨겼어요"));
        assertThat(adminQueryService.contentDetail(ContentReportTargetType.COMMENT, hiddenId, ErrorCode.COMMENT_NOT_FOUND)
                .content().state()).isEqualTo(ContentState.HIDDEN);
        assertThat(adminQueryService.search(ContentReportTargetType.COMMENT,
                new AdminModerationQueryRepository.ContentQuery(null, null, postId, null, ContentState.HIDDEN), 0, 20).content())
                .extracting(item -> item.content().id()).containsExactly(hiddenId);

        decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.COMMENT, hiddenId,
                new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, "이의 인용"));

        assertThat(commentQueryService.getComments(reporterId, postId, null).totalCount()).isEqualTo(2);
        assertThat(postQueryService.getDetail(reporterId, postId).commentCount()).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("SELECT content FROM post_comment WHERE id = ?", String.class, hiddenId))
                .isEqualTo("비방 댓글");
        assertBusiness(() -> decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.COMMENT, hiddenId,
                        new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, null)),
                ErrorCode.MODERATION_CONTENT_STATE_CONFLICT);
    }

    @Test
    void AI014_AI_리포트_신고_조치는_원본_결과와_스터디장_가림을_건드리지_않는다() {
        Long reportId = insertDoneReport();
        jdbcTemplate.update("UPDATE report SET result_json = '{\"title\": \"원본 제목\", \"summary\": \"원본 요약\"}'::jsonb "
                + "WHERE id = ?", reportId);
        jdbcTemplate.update("""
                INSERT INTO report_publication (report_id, version, content_json, published_by)
                VALUES (?, 1, '{}'::jsonb, ?)
                """, reportId, authorId);
        jdbcTemplate.update("""
                INSERT INTO report_publication_text_override
                    (report_id, field_key, action, source_text_sha256, updated_by)
                VALUES (?, 'summary', 'HIDE', repeat('a', 64), ?)
                """, reportId, authorId);
        jdbcTemplate.update("""
                INSERT INTO content_report (reporter_id, target_type, target_id, reason, description, snapshot, status)
                VALUES (?, 'AI_REPORT', ?, 'MISINFORMATION', '설명', '스냅샷', 'RECEIVED')
                """, reporterId, reportId);
        String resultBefore = jdbcTemplate.queryForObject(
                "SELECT CAST(result_json AS TEXT) FROM report WHERE id = ?", String.class, reportId);

        decisionService.decide(aiOps, AdminPermission.AI_OPS, ContentReportTargetType.AI_REPORT, reportId,
                request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, "사실과 다른 분석"));
        decisionService.decide(aiOps, AdminPermission.AI_OPS, ContentReportTargetType.AI_REPORT, reportId,
                new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, null));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT CAST(result_json AS TEXT) FROM report WHERE id = ?", String.class, reportId))
                .isEqualTo(resultBefore);
        assertThat(jdbcTemplate.queryForMap("""
                SELECT field_key, action, source_text_sha256 FROM report_publication_text_override WHERE report_id = ?
                """, reportId))
                .containsEntry("field_key", "summary")
                .containsEntry("action", "HIDE")
                .containsEntry("source_text_sha256", "a".repeat(64));
    }

    @Test
    void AI_리포트_숨김은_살아_있는_공개본만_숨기고_공개한_스터디장에게_알리며_복구하면_돌아온다() {
        Long reportId = insertDoneReport();
        Long publicationId = jdbcTemplate.queryForObject("""
                INSERT INTO report_publication (report_id, version, content_json, published_by)
                VALUES (?, 1, '{}'::jsonb, ?) RETURNING id
                """, Long.class, reportId, authorId);
        // AI 리포트 신고는 피신고자가 없다(ContentReportTargetReader.readAiReport).
        jdbcTemplate.update("""
                INSERT INTO content_report (reporter_id, target_type, target_id, reason, description, snapshot, status)
                VALUES (?, 'AI_REPORT', ?, 'MISINFORMATION', '설명', '스냅샷', 'RECEIVED')
                """, reporterId, reportId);

        decisionService.decide(aiOps, AdminPermission.AI_OPS, ContentReportTargetType.AI_REPORT, reportId,
                request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, "사실과 다른 분석"));

        assertThat(jdbcTemplate.queryForMap("SELECT status, hidden_at IS NOT NULL AS hidden FROM report_publication WHERE id = ?",
                publicationId)).containsEntry("status", "PUBLISHED").containsEntry("hidden", true);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM report WHERE id = ?", String.class, reportId))
                .isEqualTo("DONE");
        assertThat(adminQueryService.contentDetail(ContentReportTargetType.AI_REPORT, reportId, ErrorCode.REPORT_NOT_FOUND)
                .content().state()).isEqualTo(ContentState.HIDDEN);
        assertThat(notifications(authorId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("type", "CONTENT_ACTION").containsEntry("title", "AI 리포트 운영 조치 안내");
            assertThat((String) row.get("body")).contains("공개하신 AI 리포트 공개본 1건을 숨겼어요");
        });

        decisionService.decide(aiOps, AdminPermission.AI_OPS, ContentReportTargetType.AI_REPORT, reportId,
                new ModerationDecisionRequest(ModerationResult.ACTIONED, ModerationContentAction.RESTORE, null, null, null));

        assertThat(jdbcTemplate.queryForObject("SELECT hidden_at IS NULL FROM report_publication WHERE id = ?",
                Boolean.class, publicationId)).isTrue();
        assertThat(adminQueryService.contentDetail(ContentReportTargetType.AI_REPORT, reportId, ErrorCode.REPORT_NOT_FOUND)
                .content().state()).isEqualTo(ContentState.ACTIVE);
        assertThat(notifications(authorId)).extracting(row -> row.get("title"))
                .containsExactly("AI 리포트 운영 조치 안내", "AI 리포트 다시 공개 안내");

        jdbcTemplate.update("""
                UPDATE report_publication
                SET status = 'WITHDRAWN', withdrawn_at = now(), withdrawn_by = ?, withdraw_reason = 'LEADER'
                WHERE id = ?
                """, authorId, publicationId);
        insertReport(otherReporterId, "AI_REPORT", reportId, "RECEIVED");
        assertBusiness(() -> decisionService.decide(aiOps, AdminPermission.AI_OPS, ContentReportTargetType.AI_REPORT, reportId,
                        request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, null)),
                ErrorCode.MODERATION_CONTENT_STATE_CONFLICT);
        assertBusiness(() -> decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.AI_REPORT,
                        reportId, request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, null)),
                ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void 지운_채팅의_이미지는_파일_ID로_새_URL을_받을_수_없다() {
        Long fileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, original_name, s3_key, content_type,
                                       size_bytes, upload_status)
                VALUES (?, ?, 'CHAT_IMAGE', 'chat.jpg', 'chat-image/be027.jpg', 'image/jpeg', 100, 'COMPLETED')
                RETURNING id
                """, Long.class, authorId, studyId);
        Long chatId = jdbcTemplate.queryForObject("""
                INSERT INTO chat_message (study_id, sender_id, message_type, image_file_id)
                VALUES (?, ?, 'IMAGE', ?) RETURNING id
                """, Long.class, studyId, authorId, fileId);
        insertReport(reporterId, "CHAT_MESSAGE", chatId, "RECEIVED");

        decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.CHAT_MESSAGE, chatId,
                request(ModerationResult.ACTIONED, ModerationContentAction.DELETE, null));

        assertBusiness(() -> mediaService.get(authorId, fileId), ErrorCode.MEDIA_ACCESS_DENIED);
        assertBusiness(() -> mediaService.complete(authorId, fileId), ErrorCode.MEDIA_ACCESS_DENIED);
        assertThat(jdbcTemplate.queryForObject("SELECT deleted_at IS NULL FROM file_meta WHERE id = ?", Boolean.class, fileId))
                .isTrue();
    }

    @Test
    void 소통_제한은_168시간이고_제한_중에_다시_부과하면_기존_종료_시각에_이어_붙인다() {
        Long postId = insertPost();
        insertReport(reporterId, "POST", postId, "RECEIVED");
        Long decisionId = decisionService.decide(community, AdminPermission.COMMUNITY, ContentReportTargetType.POST, postId,
                request(ModerationResult.ACTIONED, ModerationContentAction.HIDE, null)).decisionId();

        MemberSanctionResponse warning = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.WARNING, ContentReportReason.ABUSE, "비방", "첫 위반", decisionId));
        Instant before = Instant.now();
        MemberSanctionResponse first = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        MemberSanctionResponse second = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.PRIVACY, null, null, null));

        assertThat(warning.endsAt()).isNull();
        assertThat(warning.active()).isFalse();
        assertThat(warning.decisionId()).isEqualTo(decisionId);
        assertThat(warning.policyVersion()).isEqualTo("PM-009 v1");
        assertThat(first.startsAt()).isBetween(before.minusSeconds(1), Instant.now());
        assertThat(Duration.between(first.startsAt(), first.endsAt())).isEqualTo(Duration.ofHours(168));
        assertThat(first.active()).isTrue();
        assertThat(second.startsAt()).isEqualTo(first.endsAt());
        assertThat(second.endsAt()).isEqualTo(first.endsAt().plus(Duration.ofHours(168)));
        assertThat(second.active()).isFalse();

        assertThat(sanctionService.list(authorId)).extracting(MemberSanctionResponse::sanctionId)
                .containsExactly(second.sanctionId(), first.sanctionId(), warning.sanctionId());
        assertThat(notifications(authorId)).filteredOn(row -> "MEMBER_SANCTION".equals(row.get("type")))
                .extracting(row -> row.get("title"))
                .containsExactly("운영 정책 위반 경고 안내", "소통 제한 안내", "소통 제한 안내");
        assertThat(notifications(authorId)).filteredOn(row -> "MEMBER_SANCTION".equals(row.get("type")))
                .allSatisfy(row -> assertThat((String) row.get("body")).doesNotContain("첫 위반"));
    }

    @Test
    void 탈퇴_회원에게는_부과할_수_없고_없는_판정은_400이며_파기하면_제재_기록을_지운다() {
        sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.WARNING, ContentReportReason.SPAM, null, null, null));
        sanctionService.impose(community, reporterId,
                new MemberSanctionRequest(MemberSanctionType.WARNING, ContentReportReason.SPAM, null, null, null));

        assertBusiness(() -> sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.WARNING, ContentReportReason.SPAM, null, null, 9999L)),
                ErrorCode.INVALID_INPUT_VALUE);
        jdbcTemplate.update("UPDATE member SET status = 'WITHDRAWN', deleted_at = now() WHERE id = ?", authorId);
        assertBusiness(() -> sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.WARNING, ContentReportReason.SPAM, null, null, null)),
                ErrorCode.MEMBER_NOT_FOUND);

        memberDataPurgeRepository.deletePersonalData(authorId, Instant.now());

        assertThat(jdbcTemplate.queryForList("SELECT member_id FROM member_sanction", Long.class))
                .containsExactly(reporterId);
    }

    @Test
    void 소통_제한은_시작부터_종료_1초_전까지_막히고_이어_붙인_연장의_끝을_종료_시각으로_준다() {
        Instant t0 = Instant.parse("2026-11-06T01:00:00Z");
        Instant t1 = t0.plus(Duration.ofHours(168));
        Instant t2 = t1.plus(Duration.ofHours(168));
        insertSanction(MemberSanctionType.WARNING, t0.minusSeconds(60), null);
        Long first = insertSanction(MemberSanctionType.COMMUNICATION_RESTRICTION, t0, t1);
        insertSanction(MemberSanctionType.COMMUNICATION_RESTRICTION, t1, t2);

        assertThat(sanctionRepository.findRestrictedUntil(authorId, t0.minusSeconds(1))).isEmpty();
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t0)).contains(t2);
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t1.minusSeconds(1))).contains(t2);
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t1)).contains(t2);
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t2.minusSeconds(1))).contains(t2);
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t2)).isEmpty();
        assertThat(sanctionRepository.findRestrictedUntil(reporterId, t0)).isEmpty();

        jdbcTemplate.update("UPDATE member_sanction SET released_at = ?, released_by_admin_id = ?, release_reason = '조기 해제' WHERE id = ?",
                Timestamp.from(t0.plusSeconds(60)), community.adminId(), first);
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t0.plusSeconds(120))).as("아직 시작 안 한 연장만 남으면 제한이 아니다").isEmpty();
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t1)).contains(t2);
    }

    @Test
    void 이어_붙은_제한_중_가운데_것만_풀면_종료_시각은_공백_앞까지만_센다() {
        Instant t0 = Instant.parse("2026-11-06T01:00:00Z");
        Instant t1 = t0.plus(Duration.ofHours(168));
        Instant t2 = t1.plus(Duration.ofHours(168));
        Instant t3 = t2.plus(Duration.ofHours(168));
        insertSanction(MemberSanctionType.COMMUNICATION_RESTRICTION, t0, t1);
        Long middle = insertSanction(MemberSanctionType.COMMUNICATION_RESTRICTION, t1, t2);
        insertSanction(MemberSanctionType.COMMUNICATION_RESTRICTION, t2, t3);
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t0)).contains(t3);

        jdbcTemplate.update("UPDATE member_sanction SET released_at = ?, released_by_admin_id = ?, release_reason = '조기 해제' WHERE id = ?",
                Timestamp.from(t0.plusSeconds(60)), community.adminId(), middle);

        assertThat(sanctionRepository.findRestrictedUntil(authorId, t0.plusSeconds(120))).as("풀린 가운데 구간 앞까지만").contains(t1);
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t1)).as("공백 구간은 제한이 아니다").isEmpty();
        assertThat(sanctionRepository.findRestrictedUntil(authorId, t2)).contains(t3);
    }

    @Test
    void 제한_중인_회원의_글_작성은_403과_종료_시각으로_막고_저장하지_않으며_내_제재에서_보인다() {
        MemberSanctionResponse first = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, "비방", "내부 메모", null));
        MemberSanctionResponse second = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        int postsBefore = jdbcTemplate.queryForObject("SELECT count(*) FROM post", Integer.class);

        assertThatThrownBy(() -> postCommandService.create(authorId, new PostCreateRequest("FREE", "제목", "본문", null, null)))
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> {
                    BusinessException business = (BusinessException) exception;
                    assertThat(business.getErrorCode()).isEqualTo(ErrorCode.COMMUNICATION_RESTRICTED);
                    assertThat(business.getData()).isEqualTo(Map.of("restrictedUntil", second.endsAt()));
                });
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM post", Integer.class)).isEqualTo(postsBefore);
        assertBusiness(() -> postCommandService.create(reporterId, new PostCreateRequest("FREE", "제목", "본문", null, null)),
                ErrorCode.UGC_RULES_AGREEMENT_REQUIRED);

        MyMemberSanctionsResponse mine = sanctionService.listMine(authorId);
        assertThat(mine.restrictedUntil()).isEqualTo(second.endsAt());
        assertThat(mine.sanctions()).extracting(MyMemberSanctionsResponse.Item::sanctionId)
                .containsExactly(second.sanctionId(), first.sanctionId());
        assertThat(mine.sanctions()).extracting(MyMemberSanctionsResponse.Item::active).containsExactly(false, true);
        assertThat(sanctionService.listMine(reporterId).restrictedUntil()).isNull();
    }

    @Test
    void 조기_해제하면_다음_요청부터_제한이_풀리고_해제_기록과_알림이_남으며_다시_해제하면_409다() {
        MemberSanctionResponse restriction = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        assertBusiness(() -> postCommandService.create(authorId, new PostCreateRequest("FREE", "제목", "본문", null, null)),
                ErrorCode.COMMUNICATION_RESTRICTED);

        MemberSanctionResponse released = sanctionService.release(community, authorId, restriction.sanctionId(),
                new MemberSanctionReleaseRequest(" 재검토 결과 비방 아님 ", true));

        assertThat(released.releasedAt()).isNotNull();
        assertThat(released.releaseReason()).isEqualTo("이의 인용: 재검토 결과 비방 아님");
        assertThat(released.active()).isFalse();
        assertThat(jdbcTemplate.queryForObject("SELECT released_by_admin_id FROM member_sanction WHERE id = ?", Long.class,
                restriction.sanctionId())).isEqualTo(community.adminId());
        assertBusiness(() -> postCommandService.create(authorId, new PostCreateRequest("FREE", "제목", "본문", null, null)),
                ErrorCode.UGC_RULES_AGREEMENT_REQUIRED);
        assertThat(sanctionService.listMine(authorId).restrictedUntil()).isNull();
        assertThat(notifications(authorId)).filteredOn(row -> "MEMBER_SANCTION_RELEASED".equals(row.get("type")))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row).containsEntry("category", "SYSTEM").containsEntry("title", "제재 해제 안내");
                    assertThat((String) row.get("body")).contains("이의제기가 받아들여져 소통 제한(", "다시 쓸 수 있어요")
                            .doesNotContain("비방 아님");
                });

        assertBusiness(() -> sanctionService.release(community, authorId, restriction.sanctionId(),
                new MemberSanctionReleaseRequest("다시", false)), ErrorCode.MEMBER_SANCTION_ALREADY_RELEASED);
        assertBusiness(() -> sanctionService.release(community, reporterId, restriction.sanctionId(),
                new MemberSanctionReleaseRequest("다른 회원", false)), ErrorCode.MEMBER_SANCTION_NOT_FOUND);
    }

    @Test
    void 이어_붙은_제한_중_앞의_것만_풀면_뒤의_것은_원래_시작_시각을_지키고_경고도_이의_인용으로_풀_수_있다() {
        MemberSanctionResponse warning = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.WARNING, ContentReportReason.ABUSE, null, null, null));
        MemberSanctionResponse first = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        MemberSanctionResponse second = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));

        sanctionService.release(community, authorId, first.sanctionId(), new MemberSanctionReleaseRequest("운영 검토", false));
        MemberSanctionResponse releasedWarning = sanctionService.release(community, authorId, warning.sanctionId(),
                new MemberSanctionReleaseRequest("재검토", true));

        assertThat(releasedWarning.releaseReason()).isEqualTo("이의 인용: 재검토");
        assertThat(sanctionService.listMine(authorId).restrictedUntil()).as("뒤 제한은 아직 시작 전이다").isNull();
        assertThat(sanctionRepository.findRestrictedUntil(authorId, second.startsAt())).contains(second.endsAt());
        assertThat(sanctionService.list(authorId)).filteredOn(row -> row.sanctionId().equals(second.sanctionId()))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.releasedAt()).isNull();
                    assertThat(row.startsAt()).isEqualTo(first.endsAt());
                });
        DateTimeFormatter kst = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));
        String upcoming = "예정된 다른 소통 제한은 그대로라 " + kst.format(second.startsAt()) + "부터 " + kst.format(second.endsAt());
        assertThat(notifications(authorId)).filteredOn(row -> "MEMBER_SANCTION_RELEASED".equals(row.get("type")))
                .extracting(row -> (String) row.get("body"))
                .satisfiesExactly(
                        body -> assertThat(body).startsWith("운영 검토 결과 소통 제한(").contains(upcoming),
                        body -> assertThat(body).startsWith("이의제기가 받아들여져 경고를 해제했어요.").contains(upcoming)
                );
    }

    @Test
    void 앞_제한을_풀어_시작_전_제한만_남았을_때_다시_부과하면_지금_시작하고_해제_알림은_구간을_나눠_안내한다() {
        MemberSanctionResponse first = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        MemberSanctionResponse second = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        sanctionService.release(community, authorId, first.sanctionId(), new MemberSanctionReleaseRequest("운영 검토", false));

        Instant before = Instant.now();
        MemberSanctionResponse third = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));

        assertThat(third.startsAt()).as("시작 전인 second 끝으로 밀리지 않는다").isBetween(before.minusSeconds(1), Instant.now());
        assertThat(third.active()).isTrue();
        assertThat(sanctionService.listMine(authorId).restrictedUntil()).as("third와 겹치는 second까지 하나로 센다")
                .isEqualTo(second.endsAt());

        sanctionService.release(community, authorId, second.sanctionId(), new MemberSanctionReleaseRequest("재검토", true));
        DateTimeFormatter kst = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));
        assertThat(notifications(authorId)).filteredOn(row -> "MEMBER_SANCTION_RELEASED".equals(row.get("type")))
                .extracting(row -> (String) row.get("body"))
                .last()
                .satisfies(body -> assertThat(body)
                        .contains("다른 소통 제한은 그대로라 " + kst.format(third.endsAt()) + "까지")
                        .doesNotContain("그 뒤"));
    }

    @Test
    void 가운데_제한을_풀면_해제_알림은_지금_구간과_다음_구간을_따로_안내한다() {
        MemberSanctionResponse first = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        MemberSanctionResponse second = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
        MemberSanctionResponse third = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));

        sanctionService.release(community, authorId, second.sanctionId(), new MemberSanctionReleaseRequest("운영 검토", false));

        DateTimeFormatter kst = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));
        assertThat(notifications(authorId)).filteredOn(row -> "MEMBER_SANCTION_RELEASED".equals(row.get("type")))
                .singleElement()
                .satisfies(row -> assertThat((String) row.get("body"))
                        .contains("다른 소통 제한은 그대로라 " + kst.format(first.endsAt()) + "까지")
                        .contains("그 뒤 " + kst.format(third.startsAt()) + "부터 " + kst.format(third.endsAt()) + "까지"));
    }

    @Test
    void 같은_제재를_동시에_해제하면_한_명만_성공하고_다른_한_명은_409다() throws Exception {
        Long sanctionId = sanctionService.impose(community, authorId,
                new MemberSanctionRequest(MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null))
                .sanctionId();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Object> outcomes = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    outcomes.add(sanctionService.release(community, authorId, sanctionId,
                            new MemberSanctionReleaseRequest("동시 해제", false)));
                } catch (BusinessException exception) {
                    outcomes.add(exception.getErrorCode());
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();

        assertThat(outcomes).hasSize(2);
        assertThat(outcomes).filteredOn(MemberSanctionResponse.class::isInstance).hasSize(1);
        assertThat(outcomes).contains(ErrorCode.MEMBER_SANCTION_ALREADY_RELEASED);
        assertThat(notifications(authorId)).filteredOn(row -> "MEMBER_SANCTION_RELEASED".equals(row.get("type"))).hasSize(1);
    }

    private static ModerationDecisionRequest request(ModerationResult result, ModerationContentAction action, String publicReason) {
        return new ModerationDecisionRequest(result, action, ContentReportReason.ABUSE, publicReason, "내부 메모");
    }

    private static void assertBusiness(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> assertThat(((BusinessException) exception).getErrorCode()).isEqualTo(expected));
    }

    private List<Map<String, Object>> notifications(Long recipientId) {
        return jdbcTemplate.queryForList("""
                SELECT category, type, actor_id, target_screen, title, body
                FROM notification WHERE recipient_id = ? ORDER BY id
                """, recipientId);
    }

    private Long insertSanction(MemberSanctionType type, Instant startsAt, Instant endsAt) {
        return sanctionRepository.insert(new MemberSanctionRepository.NewSanction(
                authorId, type, ContentReportReason.ABUSE, null, null, null, startsAt, endsAt,
                community.adminId(), community.loginId(), "PM-009 v1"
        )).id();
    }

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }

    private Long insertPost() {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '신고된 글', '본문')
                RETURNING id
                """, Long.class, authorId);
    }

    private Long insertComment(Long postId, String content) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post_comment (post_id, author_id, content) VALUES (?, ?, ?) RETURNING id
                """, Long.class, postId, authorId, content);
    }

    private Long insertDoneReport() {
        Long sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at, ended_at, ended_by_id, end_reason)
                VALUES (?, 'ENDED', now() - INTERVAL '2 hours', now() - INTERVAL '1 hour', ?, 'ALL_COMPLETED')
                RETURNING id
                """, Long.class, studyId, authorId);
        return jdbcTemplate.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage, result_json, completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', '{}'::jsonb, now())
                RETURNING id
                """, Long.class, studyId, apartmentId, sessionId);
    }

    private Long insertReport(Long reporter, String targetType, Long targetId, String status) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO content_report (
                    reporter_id, target_type, target_id, target_owner_id, reason, description, snapshot, status
                )
                VALUES (?, ?, ?, ?, 'ABUSE', '설명', '스냅샷', ?)
                RETURNING id
                """, Long.class, reporter, targetType, targetId, authorId, status);
    }
}
