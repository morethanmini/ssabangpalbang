package com.ssafy.ssabangpalbang.moderation;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Content;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentDetail;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentState;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.InboxItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Report;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.TargetDetail;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.ContentQuery;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService.InboxFilter;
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

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BE-021 관리자 신고함·콘텐츠 조회 쿼리와 V82 감사 기록을 실제 PostgreSQL에서 확인한다. */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class AdminModerationPostgresTest {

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
    @Autowired AdminModerationQueryService service;
    @Autowired AdminModerationQueryRepository repository;

    private Long authorId;
    private Long reporterId;
    private Long otherReporterId;
    private Long apartmentId;
    private Long studyId;
    private AdminPrincipal admin;

    @BeforeEach
    void setUp() {
        for (String table : List.of(
                "admin_audit_log", "admin_account_permission", "admin_account",
                "content_report", "notification", "apartment_review", "member_review",
                "chatbot_message", "chatbot_conversation", "chat_message", "post_comment", "post",
                "report", "field_session", "study_member", "study", "apartment", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        authorId = insertMember("author@example.com", "작성자");
        reporterId = insertMember("reporter@example.com", "신고자");
        otherReporterId = insertMember("other@example.com", "다른신고자");
        apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE021', '신고함 테스트 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '신고함 스터디', '검증', 4, 'IN_PROGRESS')
                RETURNING id
                """, Long.class, apartmentId, authorId);
        Long adminId = jdbcTemplate.queryForObject("""
                INSERT INTO admin_account (login_id, password_hash, name)
                VALUES ('moderator', 'hash', '운영자')
                RETURNING id
                """, Long.class);
        admin = new AdminPrincipal(adminId, "moderator", "운영자", Set.of(AdminPermission.COMMUNITY));
    }

    @Test
    void 신고함은_대상별로_묶고_가장_오래된_미처리_신고부터_보여준다() {
        Long postId = insertPost("욕설 글", "본문", null);
        Long commentId = insertComment(postId, "댓글");
        Long chatId = insertChat("괴롭힘 메시지");
        Long reviewId = insertApartmentReview("PUBLISHED", "아파트 리뷰");
        insertReport(reporterId, "POST", postId, "ABUSE", "RECEIVED", "-1 hour");
        insertReport(otherReporterId, "POST", postId, "SPAM", "DISMISSED", "-3 hour");
        insertReport(reporterId, "COMMENT", commentId, "ABUSE", "IN_REVIEW", "-2 hour");
        insertReport(reporterId, "CHAT_MESSAGE", chatId, "PRIVACY", "ACTIONED", "-5 hour");
        insertReport(reporterId, "APARTMENT_REVIEW", reviewId, "SPAM", "RECEIVED", "-9 hour");

        PageResponse<InboxItem> community = service.inbox(AdminPermission.COMMUNITY, filter(List.of()), 0, 20);

        assertThat(community.totalElements()).isEqualTo(3);
        assertThat(community.content()).extracting(InboxItem::targetType).containsExactly(
                ContentReportTargetType.COMMENT, ContentReportTargetType.POST, ContentReportTargetType.CHAT_MESSAGE);
        InboxItem post = community.content().get(1);
        assertThat(post.reportCount()).isEqualTo(2);
        assertThat(post.openReportCount()).isEqualTo(1);
        assertThat(post.reasonCounts()).containsExactlyInAnyOrderEntriesOf(Map.of(
                ContentReportReason.ABUSE, 1L, ContentReportReason.SPAM, 1L));
        assertThat(post.owner().memberId()).isEqualTo(authorId);
        assertThat(post.owner().nickname()).isEqualTo("작성자");
        assertThat(community.content().get(2).oldestOpenReportedAt()).isNull();

        PageResponse<InboxItem> received = service.inbox(
                AdminPermission.COMMUNITY, filter(List.of(ContentReportStatus.RECEIVED)), 0, 20);
        assertThat(received.content()).singleElement().satisfies(item -> {
            assertThat(item.targetId()).isEqualTo(postId);
            assertThat(item.reportCount()).isEqualTo(1);
        });

        OffsetDateTime now = OffsetDateTime.now();
        PageResponse<InboxItem> abuse = service.inbox(AdminPermission.COMMUNITY, new InboxFilter(
                List.of(), null, ContentReportReason.ABUSE, "MEMBER", authorId, now.minusMinutes(150), now), 0, 20);
        assertThat(abuse.content()).extracting(InboxItem::targetType)
                .containsExactly(ContentReportTargetType.COMMENT, ContentReportTargetType.POST);
        PageResponse<InboxItem> recent = service.inbox(AdminPermission.COMMUNITY, new InboxFilter(
                List.of(), null, null, null, null, now.minusMinutes(90), null), 0, 20);
        assertThat(recent.content()).extracting(InboxItem::targetId).containsExactly(postId);
        assertThat(service.inbox(AdminPermission.COMMUNITY, new InboxFilter(
                List.of(), null, null, "AUTO_MODERATION", null, null, null), 0, 20).content()).isEmpty();
        assertThat(service.inbox(AdminPermission.COMMUNITY, new InboxFilter(
                List.of(), null, null, null, reporterId, null, null), 0, 20).totalElements()).isZero();

        PageResponse<InboxItem> review = service.inbox(AdminPermission.REVIEW, filter(List.of()), 0, 20);
        assertThat(review.content()).extracting(InboxItem::targetId).containsExactly(reviewId);

        PageResponse<InboxItem> secondPage = service.inbox(AdminPermission.COMMUNITY, filter(List.of()), 1, 2);
        assertThat(secondPage.totalPages()).isEqualTo(2);
        assertThat(secondPage.content()).extracting(InboxItem::targetId).containsExactly(chatId);
    }

    @Test
    void 신고_대상_상세는_지워진_원문도_스냅샷과_함께_보여주고_감사_기록을_남긴다() {
        Long postId = insertPost("지워질 글", "본문", null);
        insertReport(reporterId, "POST", postId, "ABUSE", "RECEIVED", "-1 hour");
        jdbcTemplate.update("UPDATE post SET deleted_at = now() WHERE id = ?", postId);

        TargetDetail detail = service.targetDetail(
                admin, "10.0.0.1", AdminPermission.COMMUNITY, ContentReportTargetType.POST, postId);

        assertThat(detail.owner().memberId()).isEqualTo(authorId);
        assertThat(detail.content().state()).isEqualTo(ContentState.DELETED);
        assertThat(detail.reports()).singleElement().satisfies(report -> {
            assertThat(report.reporter().nickname()).isEqualTo("신고자");
            assertThat(report.snapshot()).isEqualTo("스냅샷");
            assertThat(report.description()).isEqualTo("설명");
            assertThat(report.source()).isEqualTo("MEMBER");
        });
        assertThat(jdbcTemplate.queryForMap("""
                SELECT admin_account_id, action, ip_address, target_type, target_id FROM admin_audit_log
                """))
                .containsEntry("admin_account_id", admin.adminId())
                .containsEntry("action", "REPORT_TARGET_VIEWED")
                .containsEntry("ip_address", "10.0.0.1")
                .containsEntry("target_type", "POST")
                .containsEntry("target_id", postId);
    }

    @Test
    void 신고가_없는_대상과_다른_권한의_대상은_상세를_주지_않고_감사_기록도_없다() {
        Long postId = insertPost("신고 없는 글", "본문", null);

        assertThatThrownBy(() -> service.targetDetail(
                admin, "10.0.0.1", AdminPermission.COMMUNITY, ContentReportTargetType.POST, postId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONTENT_REPORT_NOT_FOUND);
        assertThatThrownBy(() -> service.targetDetail(
                admin, "10.0.0.1", AdminPermission.COMMUNITY, ContentReportTargetType.APARTMENT_REVIEW, 1L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM admin_audit_log", Long.class)).isZero();
    }

    @Test
    void 쪽지_신고는_커뮤니티_신고함에만_보이고_상세에서_본문과_감사기록이_남는다() {
        Long messageId = jdbcTemplate.queryForObject("""
                INSERT INTO notification (recipient_id, actor_id, category, type, title, body, idempotency_key)
                VALUES (?, ?, 'MESSAGE', 'MESSAGE', '새로운 메시지가 도착했어요', '원문', 'member-message:be034')
                RETURNING id
                """, Long.class, reporterId, authorId);
        Long followNotificationId = jdbcTemplate.queryForObject("""
                INSERT INTO notification (recipient_id, actor_id, category, type, title, body, idempotency_key)
                VALUES (?, ?, 'SYSTEM', 'MEMBER_FOLLOWED', '새로운 팔로워', '팔로우 본문', 'member-followed:be034')
                RETURNING id
                """, Long.class, reporterId, authorId);
        insertReport(reporterId, "MESSAGE", messageId, "ABUSE", "RECEIVED", "-1 hour");

        PageResponse<InboxItem> community = service.inbox(AdminPermission.COMMUNITY, new InboxFilter(
                List.of(), ContentReportTargetType.MESSAGE, null, null, null, null, null), 0, 20);
        assertThat(community.content()).singleElement().satisfies(item -> {
            assertThat(item.targetId()).isEqualTo(messageId);
            assertThat(item.owner().memberId()).isEqualTo(authorId);
        });
        assertThat(service.inbox(AdminPermission.REVIEW, filter(List.of()), 0, 20).content()).isEmpty();
        assertThatThrownBy(() -> service.inbox(AdminPermission.REVIEW, new InboxFilter(
                List.of(), ContentReportTargetType.MESSAGE, null, null, null, null, null), 0, 20))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);

        TargetDetail detail = service.targetDetail(
                admin, "10.0.0.1", AdminPermission.COMMUNITY, ContentReportTargetType.MESSAGE, messageId);

        assertThat(detail.content().body()).isEqualTo("원문");
        assertThat(detail.content().author().memberId()).isEqualTo(authorId);
        assertThat(detail.content().state()).isEqualTo(ContentState.ACTIVE);
        assertThat(detail.reports()).singleElement()
                .satisfies(report -> assertThat(report.snapshot()).isEqualTo("스냅샷"));
        assertThat(jdbcTemplate.queryForMap("SELECT action, target_type, target_id FROM admin_audit_log"))
                .containsEntry("action", "REPORT_TARGET_VIEWED")
                .containsEntry("target_type", "MESSAGE")
                .containsEntry("target_id", messageId);
        // 쪽지가 아닌 알림은 MESSAGE 원문으로 읽지 않는다.
        assertThat(repository.findContent(ContentReportTargetType.MESSAGE, followNotificationId)).isEmpty();
    }

    @Test
    void 일곱_가지_신고_대상의_원문을_같은_모양으로_읽는다() {
        Long postId = insertPost("글", "본문", null);
        Long commentId = insertComment(postId, "댓글 본문");
        Long chatId = insertChat("채팅 본문");
        Long memberReviewId = jdbcTemplate.queryForObject("""
                INSERT INTO member_review (study_id, reviewer_id, reviewee_id, rating, content)
                VALUES (?, ?, ?, 2, '익명 평가')
                RETURNING id
                """, Long.class, studyId, authorId, reporterId);
        Long apartmentReviewId = insertApartmentReview("HIDDEN", "숨긴 리뷰");
        Long fieldSessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status) VALUES (?, 'ENDED') RETURNING id
                """, Long.class, studyId);
        Long aiReportId = jdbcTemplate.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, completed_at)
                VALUES (?, ?, ?, 'DONE', now())
                RETURNING id
                """, Long.class, studyId, apartmentId, fieldSessionId);
        Long conversationId = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_conversation (member_id, apartment_id) VALUES (?, ?) RETURNING id
                """, Long.class, reporterId, apartmentId);
        Long answerId = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_message (conversation_id, role, content)
                VALUES (?, 'ASSISTANT', '챗봇 답변')
                RETURNING id
                """, Long.class, conversationId);

        assertThat(content(ContentReportTargetType.COMMENT, commentId))
                .extracting(Content::parentId, Content::body, Content::state)
                .containsExactly(postId, "댓글 본문", ContentState.ACTIVE);
        assertThat(content(ContentReportTargetType.CHAT_MESSAGE, chatId))
                .extracting(Content::parentId, Content::body, Content::category)
                .containsExactly(studyId, "채팅 본문", "TEXT");
        Content memberReview = content(ContentReportTargetType.MEMBER_REVIEW, memberReviewId);
        assertThat(memberReview.author().memberId()).isEqualTo(authorId);
        assertThat(memberReview.rating()).isEqualByComparingTo(BigDecimal.valueOf(2));
        assertThat(memberReview.state()).isEqualTo(ContentState.ACTIVE);
        assertThat(content(ContentReportTargetType.APARTMENT_REVIEW, apartmentReviewId))
                .extracting(Content::parentId, Content::state, Content::category)
                .containsExactly(apartmentId, ContentState.HIDDEN, "RESIDENT");
        Content aiReport = content(ContentReportTargetType.AI_REPORT, aiReportId);
        assertThat(aiReport.author()).isNull();
        assertThat(aiReport.category()).isEqualTo("DONE");
        assertThat(content(ContentReportTargetType.CHATBOT_ANSWER, answerId))
                .extracting(Content::body, Content::author)
                .containsExactly("챗봇 답변", null);
        assertThat(repository.findContent(ContentReportTargetType.POST, postId + 1000)).isEmpty();
    }

    @Test
    void 숨긴_스터디원_평가는_상세에서_HIDDEN이고_작성자가_보인다() {
        Long memberReviewId = jdbcTemplate.queryForObject("""
                INSERT INTO member_review (study_id, reviewer_id, reviewee_id, liked, content)
                VALUES (?, ?, ?, TRUE, '숨길 평가')
                RETURNING id
                """, Long.class, studyId, authorId, reporterId);
        insertReport(otherReporterId, "MEMBER_REVIEW", memberReviewId, "ABUSE", "RECEIVED", "-1 hour");
        jdbcTemplate.update("UPDATE member_review SET status = 'HIDDEN' WHERE id = ?", memberReviewId);

        PageResponse<InboxItem> inbox = service.inbox(AdminPermission.COMMUNITY, new InboxFilter(
                List.of(), ContentReportTargetType.MEMBER_REVIEW, null, null, null, null, null), 0, 20);
        TargetDetail detail = service.targetDetail(
                admin, "10.0.0.1", AdminPermission.COMMUNITY, ContentReportTargetType.MEMBER_REVIEW,
                memberReviewId);

        assertThat(inbox.content()).singleElement().satisfies(item -> {
            assertThat(item.targetId()).isEqualTo(memberReviewId);
            assertThat(item.owner().memberId()).isEqualTo(authorId);
        });
        assertThat(detail.owner().memberId()).isEqualTo(authorId);
        assertThat(detail.content().state()).isEqualTo(ContentState.HIDDEN);
        assertThat(detail.content().author().memberId()).isEqualTo(authorId);
        assertThat(detail.content().author().nickname()).isEqualTo("작성자");
        assertThat(detail.content().body()).isEqualTo("숨길 평가");
        assertThat(detail.reports()).singleElement()
                .satisfies(report -> assertThat(report.snapshot()).isEqualTo("스냅샷"));
        assertThat(jdbcTemplate.queryForMap("SELECT action, target_type, target_id FROM admin_audit_log"))
                .containsEntry("action", "REPORT_TARGET_VIEWED")
                .containsEntry("target_type", "MEMBER_REVIEW")
                .containsEntry("target_id", memberReviewId);
        assertThatThrownBy(() -> service.targetDetail(
                admin, "10.0.0.1", AdminPermission.REVIEW, ContentReportTargetType.MEMBER_REVIEW,
                memberReviewId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void 콘텐츠_검색은_신고_없는_것도_찾고_키워드의_퍼센트를_글자로_본다() {
        Long hundred = insertPost("100% 확실", "본문", null);
        Long thousand = insertPost("1000 확실", "본문", null);
        Long deleted = insertPost("지운 글", "본문", "now()");
        insertReport(reporterId, "POST", hundred, "SPAM", "RECEIVED", "-1 hour");

        PageResponse<ContentItem> keyword = service.search(ContentReportTargetType.POST,
                new ContentQuery(" 100% ", null, null, null, null), 0, 20);
        assertThat(keyword.content()).singleElement().satisfies(item -> {
            assertThat(item.content().id()).isEqualTo(hundred);
            assertThat(item.reportCount()).isEqualTo(1);
            assertThat(item.openReportCount()).isEqualTo(1);
        });

        PageResponse<ContentItem> active = service.search(ContentReportTargetType.POST,
                new ContentQuery(null, authorId, null, "FREE", ContentState.ACTIVE), 0, 20);
        assertThat(active.content()).extracting(item -> item.content().id()).containsExactly(thousand, hundred);
        assertThat(active.content().get(0).reportCount()).isZero();

        PageResponse<ContentItem> removed = service.search(ContentReportTargetType.POST,
                new ContentQuery(null, null, null, null, ContentState.DELETED), 0, 20);
        assertThat(removed.content()).extracting(item -> item.content().id()).containsExactly(deleted);

        Long commentId = insertComment(hundred, "a".repeat(250));
        insertComment(thousand, "다른 글 댓글");
        PageResponse<ContentItem> comments = service.search(ContentReportTargetType.COMMENT,
                new ContentQuery(null, null, hundred, null, null), 0, 20);
        assertThat(comments.content()).singleElement().satisfies(item -> {
            assertThat(item.content().id()).isEqualTo(commentId);
            assertThat(item.content().body()).hasSize(200);
        });

        Long hidden = insertApartmentReview("HIDDEN", "숨긴 리뷰");
        PageResponse<ContentItem> reviews = service.search(ContentReportTargetType.APARTMENT_REVIEW,
                new ContentQuery(null, authorId, apartmentId, null, ContentState.HIDDEN), 0, 20);
        assertThat(reviews.content()).extracting(item -> item.content().id()).containsExactly(hidden);
        assertThat(reviews.totalElements()).isEqualTo(1);
    }

    @Test
    void 콘텐츠_상세는_신고_이력_요약만_주고_없으면_넘겨받은_오류로_응답한다() {
        Long reviewId = insertApartmentReview("PUBLISHED", "리뷰");
        insertReport(reporterId, "APARTMENT_REVIEW", reviewId, "SPAM", "DISMISSED", "-1 hour");

        ContentDetail detail = service.contentDetail(
                ContentReportTargetType.APARTMENT_REVIEW, reviewId, ErrorCode.RESOURCE_NOT_FOUND);

        assertThat(detail.content().rating()).isEqualByComparingTo(new BigDecimal("4.5"));
        assertThat(detail.reports()).singleElement().satisfies(report -> {
            assertThat(report.status()).isEqualTo(ContentReportStatus.DISMISSED);
            assertThat(report.reason()).isEqualTo(ContentReportReason.SPAM);
        });
        assertThatThrownBy(() -> service.contentDetail(
                ContentReportTargetType.APARTMENT_REVIEW, reviewId + 1000, ErrorCode.RESOURCE_NOT_FOUND))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    private Content content(ContentReportTargetType type, Long id) {
        return repository.findContent(type, id).orElseThrow();
    }

    private static InboxFilter filter(List<ContentReportStatus> statuses) {
        return new InboxFilter(statuses, null, null, null, null, null, null);
    }

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }

    private Long insertPost(String title, String content, String deletedAt) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content, deleted_at)
                VALUES ('FREE', ?, ?, ?, %s)
                RETURNING id
                """.formatted(deletedAt == null ? "NULL" : deletedAt), Long.class, authorId, title, content);
    }

    private Long insertComment(Long postId, String content) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO post_comment (post_id, author_id, content)
                VALUES (?, ?, ?)
                RETURNING id
                """, Long.class, postId, authorId, content);
    }

    private Long insertChat(String content) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO chat_message (study_id, sender_id, message_type, content)
                VALUES (?, ?, 'TEXT', ?)
                RETURNING id
                """, Long.class, studyId, authorId, content);
    }

    private Long insertApartmentReview(String status, String content) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment_review (apartment_id, member_id, rating, content, experience_type, status)
                VALUES (?, ?, 4.5, ?, 'RESIDENT', ?)
                RETURNING id
                """, Long.class, apartmentId, authorId, content, status);
    }

    @Test
    void BM_광고_신고는_BM_신고함에만_보이고_광고가_없어도_상세를_연다() {
        for (String type : List.of("PRESALE_CAMPAIGN", "PARTNER_PROFILE", "PROPERTY_LISTING")) {
            jdbcTemplate.update("""
                    INSERT INTO content_report (reporter_id, target_type, target_id, reason, snapshot, status)
                    VALUES (?, ?, 9001, 'MISINFORMATION', '광고 스냅샷', 'RECEIVED')
                    """, reporterId, type);
        }
        InboxFilter all = new InboxFilter(null, null, null, null, null, null, null);

        assertThat(service.inbox(AdminPermission.BM, all, 0, 20).content())
                .extracting(InboxItem::targetType)
                .containsExactlyInAnyOrder(ContentReportTargetType.PRESALE_CAMPAIGN,
                        ContentReportTargetType.PARTNER_PROFILE, ContentReportTargetType.PROPERTY_LISTING);
        assertThat(service.inbox(AdminPermission.COMMUNITY, all, 0, 20).content()).isEmpty();
        for (ContentReportTargetType type : List.of(ContentReportTargetType.PRESALE_CAMPAIGN,
                ContentReportTargetType.PARTNER_PROFILE, ContentReportTargetType.PROPERTY_LISTING)) {
            TargetDetail detail = service.targetDetail(admin, "127.0.0.1", AdminPermission.BM, type, 9001L);
            assertThat(detail.owner()).isNull();
            assertThat(detail.content()).isNull();
            assertThat(detail.reports()).singleElement().extracting(Report::snapshot).isEqualTo("광고 스냅샷");
        }
    }

    private void insertReport(
            Long reporter,
            String targetType,
            Long targetId,
            String reason,
            String status,
            String createdOffset
    ) {
        jdbcTemplate.update("""
                INSERT INTO content_report (
                    reporter_id, target_type, target_id, target_owner_id, reason, description, snapshot,
                    status, created_at
                )
                VALUES (?, ?, ?, ?, ?, '설명', '스냅샷', ?, now() + CAST(? AS INTERVAL))
                """, reporter, targetType, targetId, authorId, reason, status, createdOffset);
    }
}
