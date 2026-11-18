package com.ssafy.ssabangpalbang.moderation;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiClient;
import com.ssafy.ssabangpalbang.chatbot.integration.ChatbotAnswerRequestedEvent;
import com.ssafy.ssabangpalbang.chatbot.service.ChatbotAnswerWriter;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.request.ContentReportCreateRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Content;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentState;
import com.ssafy.ssabangpalbang.moderation.dto.response.ContentReportResponse;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportRateLimiter;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class ContentReportPostgresTest {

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
    @Autowired ContentReportService contentReportService;
    @Autowired MemberDataPurgeRepository memberDataPurgeRepository;
    @MockitoBean ContentReportRateLimiter rateLimiter;
    @MockitoBean ChatbotAiClient aiClient;
    @Autowired ChatbotAnswerWriter answerWriter;
    @Autowired AdminModerationQueryRepository adminReports;

    private Long reporterId;
    private Long authorId;
    private Long apartmentId;
    private Long postId;

    @BeforeEach
    void setUp() {
        when(rateLimiter.tryAcquire(any())).thenReturn(true);
        for (String table : List.of(
                "content_report", "notification", "chatbot_message", "chatbot_conversation",
                "chat_message", "post_comment", "post", "report", "field_session",
                "member_review_tag", "member_review",
                "study_member", "study", "apartment", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }

        reporterId = insertMember("reporter@example.com", "신고자");
        authorId = insertMember("author@example.com", "작성자");
        apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE019', '신고 테스트 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        postId = jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '제목', '본문')
                RETURNING id
                """, Long.class, authorId);
    }

    @Test
    void 신고를_접수하고_같은_대상_재신고는_새로_만들지_않고_사유만_바꾼다() {
        ContentReportResponse first = report(ContentReportTargetType.POST, postId,
                ContentReportReason.SPAM, null);
        ContentReportResponse second = report(ContentReportTargetType.POST, postId,
                ContentReportReason.ABUSE, "  욕설이 있어요  ");

        assertThat(first.duplicate()).isFalse();
        assertThat(second.duplicate()).isTrue();
        assertThat(second.reportId()).isEqualTo(first.reportId());
        assertThat(second.reason()).isEqualTo(ContentReportReason.ABUSE);
        assertThat(jdbcTemplate.queryForMap(
                "SELECT target_owner_id, snapshot, description FROM content_report"
        )).containsEntry("target_owner_id", authorId)
                .containsEntry("snapshot", "제목\n\n본문")
                .containsEntry("description", "욕설이 있어요");
    }

    @Test
    void 동시에_같은_대상을_신고해도_한_건만_남는다() throws Exception {
        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ContentReportResponse>> results = new ArrayList<>();
        Callable<ContentReportResponse> task = () -> {
            start.await();
            return report(ContentReportTargetType.POST, postId, ContentReportReason.SPAM, null);
        };
        for (int i = 0; i < threads; i++) {
            results.add(executor.submit(task));
        }
        start.countDown();

        long created = 0;
        for (Future<ContentReportResponse> result : results) {
            if (!result.get().duplicate()) {
                created++;
            }
        }
        executor.shutdown();

        assertThat(created).isEqualTo(1);
        assertThat(countReports()).isEqualTo(1);
    }

    @Test
    void 본인_콘텐츠는_신고할_수_없다() {
        Long myPostId = jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '내 글', '본문')
                RETURNING id
                """, Long.class, reporterId);

        assertThatThrownBy(() -> report(ContentReportTargetType.POST, myPostId,
                ContentReportReason.SPAM, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_SELF_TARGET);
    }

    @Test
    void 볼_수_없는_대상은_없는_것과_같이_404다() {
        jdbcTemplate.update("UPDATE post SET deleted_at = now() WHERE id = ?", postId);
        Long studyId = insertStudy(authorId);
        Long chatId = jdbcTemplate.queryForObject("""
                INSERT INTO chat_message (study_id, sender_id, message_type, content)
                VALUES (?, ?, 'TEXT', '스터디 밖 신고자')
                RETURNING id
                """, Long.class, studyId, authorId);
        Long reportId = insertReport(studyId, "PENDING");
        Long conversationId = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_conversation (member_id, apartment_id)
                VALUES (?, ?)
                RETURNING id
                """, Long.class, authorId, apartmentId);
        Long answerId = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_message (conversation_id, role, content)
                VALUES (?, 'ASSISTANT', '남의 대화 답변')
                RETURNING id
                """, Long.class, conversationId);

        assertTargetNotFound(ContentReportTargetType.POST, postId);
        assertTargetNotFound(ContentReportTargetType.CHAT_MESSAGE, chatId);
        assertTargetNotFound(ContentReportTargetType.AI_REPORT, reportId);
        assertTargetNotFound(ContentReportTargetType.CHATBOT_ANSWER, answerId);
        assertThat(countReports()).isZero();
    }

    @Test
    void 스터디_멤버는_채팅을_신고할_수_있고_완료_리포트는_누구나_문구_위치별로_신고할_수_있다() {
        Long studyId = insertStudy(authorId);
        jdbcTemplate.update("""
                INSERT INTO study_member (study_id, member_id, status)
                VALUES (?, ?, 'ACTIVE')
                """, studyId, reporterId);
        Long chatId = jdbcTemplate.queryForObject("""
                INSERT INTO chat_message (study_id, sender_id, message_type, content)
                VALUES (?, ?, 'TEXT', '괴롭힘 메시지')
                RETURNING id
                """, Long.class, studyId, authorId);
        Long otherStudyId = insertStudy(authorId);
        Long doneReportId = insertReport(otherStudyId, "DONE");

        report(ContentReportTargetType.CHAT_MESSAGE, chatId, ContentReportReason.ABUSE, null);
        report(ContentReportTargetType.AI_REPORT, doneReportId,
                ContentReportReason.MISINFORMATION, null);
        ContentReportResponse summary = contentReportService.create(reporterId,
                new ContentReportCreateRequest(ContentReportTargetType.AI_REPORT, doneReportId,
                        "SUMMARY", ContentReportReason.MISINFORMATION, null));
        ContentReportResponse summaryAgain = contentReportService.create(reporterId,
                new ContentReportCreateRequest(ContentReportTargetType.AI_REPORT, doneReportId,
                        " SUMMARY ", ContentReportReason.MISINFORMATION, null));

        assertThat(summary.targetPart()).isEqualTo("SUMMARY");
        assertThat(summaryAgain.duplicate()).isTrue();
        assertThat(countReports()).isEqualTo(3);
    }

    @Test
    void 받은_쪽지를_신고하면_발신자와_본문_스냅샷이_남는다() {
        Long messageId = insertNotification(reporterId, authorId, "MESSAGE", "원문");

        ContentReportResponse created = report(ContentReportTargetType.MESSAGE, messageId,
                ContentReportReason.ABUSE, null);

        assertThat(created.duplicate()).isFalse();
        assertThat(created.targetType()).isEqualTo(ContentReportTargetType.MESSAGE);
        assertThat(jdbcTemplate.queryForMap(
                "SELECT target_type, target_id, target_owner_id, snapshot FROM content_report"
        )).containsEntry("target_type", "MESSAGE")
                .containsEntry("target_id", messageId)
                .containsEntry("target_owner_id", authorId)
                .containsEntry("snapshot", "원문");
    }

    @Test
    void 남이_받은_쪽지나_쪽지가_아닌_알림은_404다() {
        Long thirdId = insertMember("third@example.com", "제삼자");
        Long othersMessageId = insertNotification(thirdId, authorId, "MESSAGE", "남의 쪽지");
        Long followNotificationId = insertNotification(reporterId, authorId, "MEMBER_FOLLOWED", "팔로우 알림");
        Long systemMessageId = insertNotification(reporterId, null, "MESSAGE", "발신자 없는 행");

        assertTargetNotFound(ContentReportTargetType.MESSAGE, othersMessageId);
        assertTargetNotFound(ContentReportTargetType.MESSAGE, followNotificationId);
        assertTargetNotFound(ContentReportTargetType.MESSAGE, systemMessageId);
        assertTargetNotFound(ContentReportTargetType.MESSAGE, othersMessageId + 1000);
        assertThat(countReports()).isZero();
    }

    @Test
    void 다른_회원의_신고는_조회할_수_없다() {
        ContentReportResponse created = report(ContentReportTargetType.POST, postId,
                ContentReportReason.SPAM, null);

        assertThat(contentReportService.get(reporterId, created.reportId()).reportId())
                .isEqualTo(created.reportId());
        assertThatThrownBy(() -> contentReportService.get(authorId, created.reportId()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_NOT_FOUND);
    }

    @Test
    void 신고자_파기_시_신고_기록은_남고_신고자_연결만_끊긴다() {
        report(ContentReportTargetType.POST, postId, ContentReportReason.SPAM, null);

        memberDataPurgeRepository.deletePersonalData(reporterId, Instant.now());

        assertThat(countReports()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT reporter_id FROM content_report", Long.class
        )).isNull();
    }

    private ContentReportResponse report(
            ContentReportTargetType type,
            Long targetId,
            ContentReportReason reason,
            String description
    ) {
        return contentReportService.create(
                reporterId,
                new ContentReportCreateRequest(type, targetId, null, reason, description)
        );
    }

    private void assertTargetNotFound(ContentReportTargetType type, Long targetId) {
        assertThatThrownBy(() -> report(type, targetId, ContentReportReason.OTHER, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND);
    }

    private Integer countReports() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM content_report", Integer.class);
    }

    @Test
    void 답변_생성부터_신고와_관리자_조회까지_당시_버전이_유지된다() {
        Long conversation = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_conversation (member_id, apartment_id) VALUES (?, ?) RETURNING id
                """, Long.class, reporterId, apartmentId);
        Long message = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_message (conversation_id, role, status)
                VALUES (?, 'ASSISTANT', 'PENDING') RETURNING id
                """, Long.class, conversation);
        when(aiClient.generateAnswer(any())).thenReturn(new ChatbotAiAnswerResponse(
                "WEB", "웹 기반", "테스트 답변", List.of(), null, false,
                new ChatbotAiAnswerResponse.Generation("LLM", "gms-gemini", "requested-alias",
                        "resolved-version-original", "chatbot-answer-dates-v1")));
        answerWriter.generate(new ChatbotAnswerRequestedEvent(conversation, message, apartmentId, "테스트", "질문"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT generation_json->>'modelVersion' FROM chatbot_message WHERE id=?", String.class, message
        )).isEqualTo("resolved-version-original");

        ContentReportResponse first = report(ContentReportTargetType.CHATBOT_ANSWER, message,
                ContentReportReason.MISINFORMATION, "근거 확인");
        assertThat(adminReports.findReports(ContentReportTargetType.CHATBOT_ANSWER, message)
                .get(0).report().generation().get("modelVersion").asText()).isEqualTo("resolved-version-original");
        jdbcTemplate.update("UPDATE chatbot_message SET generation_json = '{\"mode\":\"LLM\",\"modelVersion\":\"new-version\"}'::jsonb WHERE id=?", message);
        ContentReportResponse duplicate = report(ContentReportTargetType.CHATBOT_ANSWER, message,
                ContentReportReason.OTHER, "재신고");
        assertThat(duplicate.reportId()).isEqualTo(first.reportId());
        assertThat(duplicate.duplicate()).isTrue();
        jdbcTemplate.update("DELETE FROM chatbot_message WHERE id=?", message);
        assertThat(adminReports.findReports(ContentReportTargetType.CHATBOT_ANSWER, message)
                .get(0).report().generation().get("modelVersion").asText()).isEqualTo("resolved-version-original");
        assertThat(adminReports.findContent(ContentReportTargetType.CHATBOT_ANSWER, message)).isEmpty();
    }

    @Test
    void 예전_답변의_모델을_추정하지_않고_미완료_답변은_신고하지_못한다() {
        Long conversation = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_conversation (member_id, apartment_id) VALUES (?, ?) RETURNING id
                """, Long.class, reporterId, apartmentId);
        Long message = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_message (conversation_id, role, status, content, completed_at)
                VALUES (?, 'ASSISTANT', 'COMPLETED', '과거 답변', now()) RETURNING id
                """, Long.class, conversation);
        report(ContentReportTargetType.CHATBOT_ANSWER, message, ContentReportReason.OTHER, null);
        assertThat(adminReports.findReports(ContentReportTargetType.CHATBOT_ANSWER, message)
                .get(0).report().generation()).isNull();
        // AI-014 AC2: 챗봇 답변 스냅샷도 AI 문장임을 밝힌다(사용자 질문은 넣지 않는다).
        assertThat(jdbcTemplate.queryForObject(
                "SELECT snapshot FROM content_report WHERE target_type = 'CHATBOT_ANSWER' AND target_id = ?",
                String.class, message)).isEqualTo("[AI 생성 답변]\n과거 답변");
        Long pending = jdbcTemplate.queryForObject("""
                INSERT INTO chatbot_message (conversation_id, role, status)
                VALUES (?, 'ASSISTANT', 'PENDING') RETURNING id
                """, Long.class, conversation);
        assertTargetNotFound(ContentReportTargetType.CHATBOT_ANSWER, pending);
    }

    @Test
    void AI_리포트_신고는_신고한_위치의_문구와_생성_버전을_당시대로_남긴다() {
        Long reportId = insertReport(insertStudy(authorId), "DONE");
        jdbcTemplate.update("""
                UPDATE report SET result_json = ?::jsonb, generation_json = ?::jsonb WHERE id = ?
                """, """
                {"title": "리포트 제목", "summary": "전체 요약", "categories": [{"category": "교통",
                  "summary": "교통 요약", "participantOpinions": [
                    {"participantLabel": "참여자 1", "summary": "역이 가깝다"},
                    {"participantLabel": "참여자 2", "summary": "버스가 적다"}]}]}
                """, """
                {"mode": "LLM", "provider": "gms-gemini", "modelName": "alias",
                 "modelVersion": "version-original", "promptVersion": "sha256-original"}
                """, reportId);

        report(ContentReportTargetType.AI_REPORT, reportId, ContentReportReason.MISINFORMATION, null);
        for (String part : List.of("SUMMARY", "CATEGORY:교통", "CATEGORY:없는분야")) {
            contentReportService.create(reporterId, new ContentReportCreateRequest(
                    ContentReportTargetType.AI_REPORT, reportId, part, ContentReportReason.MISINFORMATION, null));
        }
        jdbcTemplate.update("""
                UPDATE report SET result_json = '{"title": "새 제목", "summary": "새 요약"}'::jsonb,
                    generation_json = '{"mode": "LLM", "modelVersion": "version-new"}'::jsonb
                WHERE id = ?
                """, reportId);
        assertThat(contentReportService.create(reporterId, new ContentReportCreateRequest(
                ContentReportTargetType.AI_REPORT, reportId, "SUMMARY", ContentReportReason.OTHER, "재신고"))
                .duplicate()).isTrue();

        Map<String, String> snapshots = new HashMap<>();
        jdbcTemplate.query("SELECT target_part, snapshot FROM content_report WHERE target_id = ?",
                rs -> { snapshots.put(rs.getString("target_part"), rs.getString("snapshot")); }, reportId);
        assertThat(snapshots)
                .hasSize(4)
                // AI-014 AC2: AI 문장임을 밝히고, 참여자 의견도 원문이 아닌 AI 요약임을 표시한다.
                .containsEntry("", "[AI 생성 리포트]\n리포트 제목\n\n전체 요약")
                .containsEntry("SUMMARY", "[AI 생성 리포트]\n전체 요약")
                .containsEntry("CATEGORY:교통",
                        "[AI 생성 리포트]\n교통 요약\n참여자 1 의견(AI 요약): 역이 가깝다\n참여자 2 의견(AI 요약): 버스가 적다")
                .containsEntry("CATEGORY:없는분야", null);
        assertThat(adminReports.findReports(ContentReportTargetType.AI_REPORT, reportId))
                .hasSize(4)
                .allSatisfy(item -> assertThat(item.report().generation().get("modelVersion").asText())
                        .isEqualTo("version-original"));
    }

    @Test
    void 공개_평가를_신고하면_작성자가_피신고자이고_태그_좋아요_본문이_스냅샷에_남는다() {
        Long revieweeId = insertMember("reviewee@example.com", "피평가자");
        Long reviewId = insertMemberReview(authorId, revieweeId, true, "본문",
                "PUNCTUAL", "SHARES_INFO");

        ContentReportResponse created = report(ContentReportTargetType.MEMBER_REVIEW, reviewId,
                ContentReportReason.ABUSE, null);
        ContentReportResponse byReviewee = contentReportService.create(revieweeId,
                new ContentReportCreateRequest(ContentReportTargetType.MEMBER_REVIEW, reviewId,
                        null, ContentReportReason.ABUSE, null));

        assertThat(created.duplicate()).isFalse();
        assertThat(byReviewee.duplicate()).isFalse();
        assertThat(jdbcTemplate.queryForList("""
                SELECT target_type, target_owner_id, snapshot
                FROM content_report
                WHERE target_id = ?
                """, reviewId))
                .hasSize(2)
                .allSatisfy(row -> assertThat(row)
                        .containsEntry("target_type", "MEMBER_REVIEW")
                        .containsEntry("target_owner_id", authorId)
                        .containsEntry("snapshot",
                                "태그: 시간 약속을 잘 지켜요, 정보 공유를 잘해요\n좋아요: 예\n\n본문"));
    }

    @Test
    void 본문_없는_평가도_태그와_좋아요로_스냅샷을_남긴다() {
        Long revieweeId = insertMember("reviewee@example.com", "피평가자");
        Long reviewId = insertMemberReview(authorId, revieweeId, false, null, "PUNCTUAL");

        report(ContentReportTargetType.MEMBER_REVIEW, reviewId, ContentReportReason.OTHER, null);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT snapshot FROM content_report WHERE target_id = ?", String.class, reviewId
        )).isEqualTo("태그: 시간 약속을 잘 지켜요\n좋아요: 아니오");
    }

    @Test
    void 스냅샷_태그는_코드_알파벳순이_아니라_저장한_순서다() {
        Long revieweeId = insertMember("reviewee@example.com", "피평가자");
        Long reviewId = insertMemberReview(authorId, revieweeId, true, null,
                "SHARES_INFO", "PUNCTUAL");

        report(ContentReportTargetType.MEMBER_REVIEW, reviewId, ContentReportReason.OTHER, null);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT snapshot FROM content_report WHERE target_id = ?", String.class, reviewId
        )).isEqualTo("태그: 정보 공유를 잘해요, 시간 약속을 잘 지켜요\n좋아요: 예");
    }

    @Test
    void 숨긴_평가와_탈퇴_대기_회원이_받은_평가는_404다() {
        Long revieweeId = insertMember("reviewee@example.com", "피평가자");
        Long withdrawnId = insertMember("withdrawn@example.com", "탈퇴대기");
        Long deletedId = insertMember("deleted@example.com", "파기전");
        Long hiddenReviewId = insertMemberReview(authorId, revieweeId, true, "숨긴 평가", "PUNCTUAL");
        jdbcTemplate.update("UPDATE member_review SET status = 'HIDDEN' WHERE id = ?", hiddenReviewId);
        Long withdrawnReviewId = insertMemberReview(authorId, withdrawnId, true, null);
        jdbcTemplate.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", withdrawnId);
        Long deletedReviewId = insertMemberReview(authorId, deletedId, true, null);
        jdbcTemplate.update("UPDATE member SET deleted_at = now() WHERE id = ?", deletedId);

        assertTargetNotFound(ContentReportTargetType.MEMBER_REVIEW, hiddenReviewId);
        assertTargetNotFound(ContentReportTargetType.MEMBER_REVIEW, withdrawnReviewId);
        assertTargetNotFound(ContentReportTargetType.MEMBER_REVIEW, deletedReviewId);
        assertTargetNotFound(ContentReportTargetType.MEMBER_REVIEW, deletedReviewId + 999_999);
        assertThat(countReports()).isZero();
    }

    @Test
    void 작성자가_자기_평가를_신고하면_SELF_TARGET이다() {
        Long reviewId = insertMemberReview(reporterId, authorId, true, null);

        assertThatThrownBy(() -> report(ContentReportTargetType.MEMBER_REVIEW, reviewId,
                ContentReportReason.SPAM, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_SELF_TARGET);
        assertThat(countReports()).isZero();
    }

    @Test
    void 같은_평가_재신고는_기존_신고를_돌려준다() {
        Long revieweeId = insertMember("reviewee@example.com", "피평가자");
        Long reviewId = insertMemberReview(authorId, revieweeId, true, "본문");

        ContentReportResponse first = report(ContentReportTargetType.MEMBER_REVIEW, reviewId,
                ContentReportReason.SPAM, null);
        ContentReportResponse again = report(ContentReportTargetType.MEMBER_REVIEW, reviewId,
                ContentReportReason.ABUSE, null);

        assertThat(again.duplicate()).isTrue();
        assertThat(again.reportId()).isEqualTo(first.reportId());
        assertThat(countReports()).isEqualTo(1);
    }

    @Test
    void 신고_뒤_평가를_숨겨도_신고와_스냅샷은_남고_관리자_원문은_HIDDEN으로_읽힌다() {
        Long revieweeId = insertMember("reviewee@example.com", "피평가자");
        Long reviewId = insertMemberReview(authorId, revieweeId, true, "원문", "PUNCTUAL");
        report(ContentReportTargetType.MEMBER_REVIEW, reviewId, ContentReportReason.ABUSE, null);

        jdbcTemplate.update("UPDATE member_review SET status = 'HIDDEN' WHERE id = ?", reviewId);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT snapshot FROM content_report WHERE target_id = ?", String.class, reviewId
        )).isEqualTo("태그: 시간 약속을 잘 지켜요\n좋아요: 예\n\n원문");
        Content content = adminReports
                .findContent(ContentReportTargetType.MEMBER_REVIEW, reviewId)
                .orElseThrow();
        assertThat(content.state()).isEqualTo(ContentState.HIDDEN);
        assertThat(content.body()).isEqualTo("원문");
        assertThat(content.author().memberId()).isEqualTo(authorId);
        assertThat(adminReports.findReports(ContentReportTargetType.MEMBER_REVIEW, reviewId)).hasSize(1);
    }

    private Long insertMemberReview(
            Long reviewerId,
            Long revieweeId,
            boolean liked,
            String content,
            String... tagCodes
    ) {
        Long studyId = insertStudy(reviewerId);
        Long reviewId = jdbcTemplate.queryForObject("""
                INSERT INTO member_review (study_id, reviewer_id, reviewee_id, liked, content)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, studyId, reviewerId, revieweeId, liked, content);
        for (String tagCode : tagCodes) {
            jdbcTemplate.update(
                    "INSERT INTO member_review_tag (review_id, tag_code) VALUES (?, ?)",
                    reviewId,
                    tagCode
            );
        }
        return reviewId;
    }

    private Long insertMember(String email, String nickname) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, email, nickname);
    }

    private Long insertNotification(Long recipientId, Long actorId, String type, String body) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO notification (recipient_id, actor_id, category, type, title, body, idempotency_key)
                VALUES (?, ?, 'MESSAGE', ?, '새로운 메시지가 도착했어요', ?, gen_random_uuid()::text)
                RETURNING id
                """, Long.class, recipientId, actorId, type, body);
    }

    private Long insertReport(Long studyId, String status) {
        Long sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status)
                VALUES (?, 'ENDED')
                RETURNING id
                """, Long.class, studyId);
        return jdbcTemplate.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, completed_at)
                VALUES (?, ?, ?, ?, CASE WHEN ? = 'DONE' THEN now() END)
                RETURNING id
                """, Long.class, studyId, apartmentId, sessionId, status, status);
    }

    private Long insertStudy(Long leaderId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '신고 테스트 스터디', '신고 검증', 4, 'IN_PROGRESS')
                RETURNING id
                """, Long.class, apartmentId, leaderId);
    }
}
