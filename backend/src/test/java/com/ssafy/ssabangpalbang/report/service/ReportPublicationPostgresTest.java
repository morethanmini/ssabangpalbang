package com.ssafy.ssabangpalbang.report.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.chatbot.config.ChatbotPhotoProperties;
import com.ssafy.ssabangpalbang.chatbot.dto.response.ChatbotMessageListResponse;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotPublicPhotoRepository;
import com.ssafy.ssabangpalbang.chatbot.service.ChatbotPublicPhotoService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction;
import com.ssafy.ssabangpalbang.moderation.repository.ModerationDecisionRepository;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import com.ssafy.ssabangpalbang.moderation.text.AiOutputModerationPolicy;
import com.ssafy.ssabangpalbang.moderation.text.CommunityTextModerator;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.privacy.PublicTextResidualRiskDetector;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ExcludedPhoto;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ExclusionReason;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextFields;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextOverride.Action;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPublicationTextOverrideRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse.Blocker;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import jakarta.validation.Validation;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-34(BE-011) 리포트 공개본을 실제 PostgreSQL(Flyway 전체)에서 검증한다: 동의 누락·텍스트 위험·처리 실패 차단,
 * 스터디장 전용, 중복 요청, 사진 사본 승인·재처리·제외 구성, 공개 JSON의 비공개 필드 부재, 공개 뒤 사본 회수,
 * S15P31F104-36(BE-012) 스터디장 철회·동의 철회·사진 승인 철회와 재공개.
 */
@Tag("postgres")
@Testcontainers
class ReportPublicationPostgresTest {

    private static final String SECRET_MEMO = "현관 비밀번호 메모 원문";
    private static final String RESULT_JSON = """
            {
              "title": "%s",
              "summary": "%s",
              "metrics": {"totalChecklistItemCount": 2, "completedChecklistItemCount": 1,
                          "averageCompletionRate": 50.0, "fieldRecordCount": 3},
              "topPositiveFeatures": [{"rank": 1, "label": "조용함", "summary": "밤에도 조용합니다",
                                       "mentionCount": 1, "participantRefs": ["P1"]}],
              "topCautionFeatures": [],
              "commonOpinions": [],
              "conflictingOpinions": [],
              "categories": [{"category": "NOISE", "summary": "소음이 적습니다", "positiveOpinionCount": 1,
                              "cautionOpinionCount": 0, "dataSufficient": true,
                              "participantOpinions": [{"participantRef": "P1", "participantLabel": "참여자 1",
                                                       "opinionType": "POSITIVE", "summary": "조용해요"}]}]
            }
            """;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbc;
    private static JdbcClient jdbcClient;

    private ReportPublicationService service;
    private MemberRepository members;
    private UgcRulesAgreementService ugcRules;
    private MediaAccessUrlProvider urls;
    private long leader;
    private long participant;
    private long outsider;
    private long studyId;
    private long sessionId;
    private long itemId;
    private long reportId;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbc = new JdbcTemplate(dataSource);
        jdbcClient = JdbcClient.create(dataSource);
    }

    @BeforeEach
    void setUp() {
        members = mock(MemberRepository.class);
        ugcRules = mock(UgcRulesAgreementService.class);
        Member active = mock(Member.class);
        when(active.getStatus()).thenReturn(MemberStatus.ACTIVE);
        when(members.findById(anyLong())).thenReturn(Optional.of(active));
        urls = mock(MediaAccessUrlProvider.class);
        when(urls.issueAll(any())).thenAnswer(invocation -> ((Collection<Long>) invocation.getArgument(0)).stream()
                .collect(Collectors.toMap(Function.identity(),
                        id -> new MediaAccessUrl("https://media.test/" + id, Instant.parse("2026-10-29T02:00:00Z")))));
        service = new ReportPublicationService(
                members,
                new ReportPublicationRepository(jdbcClient),
                new ObjectMapper().findAndRegisterModules(),
                Validation.buildDefaultValidatorFactory().getValidator(),
                new PublicTextPrivacyInspector(),
                new PublicTextResidualRiskDetector(),
                urls,
                ugcRules,
                new AiOutputModerationPolicy(new CommunityTextModerator(new PublicTextPrivacyInspector()))
        );
        seed("임장 리포트", "단지 동선이 편합니다");
    }

    @Test
    void 기록_작성자_전원이_동의해야_공개되고_공개_JSON에는_원본_필드가_없다() {
        service.consent(leader, reportId);

        assertThatThrownBy(() -> service.publish(leader, reportId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_CONSENT_MISSING);
        assertThat(service.preview(participant, reportId).blockers()).containsExactly(Blocker.CONSENT_MISSING);

        service.consent(participant, reportId);
        service.consent(participant, reportId);
        ReportPublicationResponse published = service.publish(leader, reportId);

        assertThat(published.reportId()).isEqualTo(reportId);
        assertThat(published.version()).isEqualTo(1);
        assertThat(published.content().title()).isEqualTo("임장 리포트");
        assertThat(published.content().categories().get(0).participantOpinions().get(0).participantLabel())
                .isEqualTo("참여자 1");
        String stored = jdbc.queryForObject(
                "SELECT CAST(content_json AS TEXT) FROM report_publication WHERE id = ?", String.class,
                published.publicationId());
        assertThat(stored).doesNotContain("participantRef", "P1", SECRET_MEMO, "photoFileId", "authorId");
        assertThat(service.get(outsider, published.publicationId()).publicationId())
                .isEqualTo(published.publicationId());
    }

    @Test
    void 다시_요청해도_공개본은_하나고_같은_공개본을_돌려준다() {
        consentAll();

        ReportPublicationResponse first = service.publish(leader, reportId);
        ReportPublicationResponse second = service.publish(leader, reportId);

        assertThat(second.publicationId()).isEqualTo(first.publicationId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM report_publication WHERE report_id = ?",
                Long.class, reportId)).isEqualTo(1L);
        assertThat(service.preview(leader, reportId).publicationId()).isEqualTo(first.publicationId());
        // 잠금을 우회한 동시 삽입도 DB가 막는다(살아 있는 공개본은 리포트당 하나).
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO report_publication (report_id, version, content_json, published_by)
                VALUES (?, 2, '{}'::jsonb, ?)
                """, reportId, leader)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 스터디장만_공개하고_참여자만_동의한다() {
        consentAll();

        assertError(() -> service.publish(participant, reportId), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        assertError(() -> service.consent(outsider, reportId), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        assertError(() -> service.preview(outsider, reportId), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
    }

    @Test
    void 가리지_않은_전화번호나_보류_문구가_있으면_공개하지_않는다() {
        seed("임장 리포트", "관리실 010-1234-5678로 연락");
        consentAll();
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_TEXT_RISK);
        assertThat(service.preview(leader, reportId).textRiskCount()).isEqualTo(1);

        seed(PublicTextResidualRiskDetector.HELD_PLACEHOLDER, "요약");
        consentAll();
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_TEXT_RISK);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM report_publication WHERE report_id = ?",
                Long.class, reportId)).isZero();
    }

    @Test
    void BE010_스터디장이_위험_문장을_가리면_원본은_그대로고_공개본에는_가림_문구만_남는다() {
        seed(PublicTextResidualRiskDetector.HELD_PLACEHOLDER, "관리실 010-1234-5678로 연락");
        consentAll();
        ReportPublicationPreviewResponse before = service.preview(participant, reportId);
        assertThat(before.textRisks()).extracting(ReportPublicationPreviewResponse.TextRisk::fieldKey)
                .containsExactly("title", "summary");
        assertThat(before.textRisks().get(0).reasons()).containsExactly("HELD");
        assertThat(before.textRisks().get(1).reasons()).contains("PHONE");
        assertThat(before.textRisks().toString()).doesNotContain("010-1234-5678");
        assertThat(before.hiddenTextFieldKeys()).isEmpty();

        hide("summary");
        hide("title");
        ReportPublicationPreviewResponse after = service.preview(leader, reportId);
        assertThat(after.textRiskCount()).isZero();
        // 가린 필드는 textRisks에서 빠지고 되돌리기 대상으로 공개본 필드 순서대로 보인다.
        assertThat(after.hiddenTextFieldKeys()).containsExactly("title", "summary");
        assertThat(service.preview(participant, reportId).hiddenTextFieldKeys()).containsExactly("title", "summary");
        ReportPublicationResponse published = service.publish(leader, reportId);

        assertThat(published.content().title()).isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
        assertThat(published.content().summary()).isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
        assertThat(published.content().topPositiveFeatures().get(0).summary()).isEqualTo("밤에도 조용합니다");
        String stored = jdbc.queryForObject(
                "SELECT CAST(content_json AS TEXT) FROM report_publication WHERE id = ?", String.class,
                published.publicationId());
        assertThat(stored).doesNotContain("010-1234-5678", PublicTextResidualRiskDetector.HELD_PLACEHOLDER);
        assertThat(jdbc.queryForObject("SELECT CAST(result_json AS TEXT) FROM report WHERE id = ?", String.class,
                reportId)).contains("010-1234-5678");
    }

    @Test
    void AI014_AI_문장에_금칙어가_있으면_그_문장만_보류하고_가린_뒤_공개해도_원본과_가림은_그대로다() {
        seed("임장 리포트", "자세한 건 https://open.kakao.com/o/sAbCdEf 방에서 이야기해요");
        consentAll();
        ReportPublicationPreviewResponse before = service.preview(leader, reportId);
        assertThat(before.textRisks()).extracting(ReportPublicationPreviewResponse.TextRisk::fieldKey)
                .containsExactly("summary");
        assertThat(before.textRisks().get(0).reasons()).contains("HARMFUL");
        assertThat(before.textRisks().toString()).doesNotContain("open.kakao.com");
        assertThat(before.blockers()).contains(Blocker.TEXT_RISK);

        hide("summary");
        ReportPublicationResponse published = service.publish(leader, reportId);

        assertThat(published.content().title()).isEqualTo("임장 리포트");
        assertThat(published.content().summary()).isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
        assertThat(jdbc.queryForObject("SELECT CAST(result_json AS TEXT) FROM report WHERE id = ?", String.class,
                reportId)).contains("open.kakao.com");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM report_publication_text_override WHERE report_id = ? AND field_key = 'summary'",
                Integer.class, reportId)).isEqualTo(1);
    }

    @Test
    void BE010_위험이_아닌_필드와_스터디장이_아닌_회원은_가리지_못한다() {
        seed("임장 리포트", "관리실 010-1234-5678로 연락");
        consentAll();
        long otherLeader = leader;
        long otherReport = reportId;
        seed("임장 리포트", "관리실 010-1234-5678로 연락");

        assertError(() -> hide("title"), ErrorCode.REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED);
        assertError(() -> hide("categories.9.summary"), ErrorCode.INVALID_INPUT_VALUE);
        assertError(() -> service.saveTextOverride(participant, reportId,
                        new ReportPublicationTextOverrideRequest("summary", Action.HIDE)),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        // 다른 스터디의 스터디장은 이 리포트를 가리거나 되돌리지 못한다(IDOR).
        assertError(() -> service.saveTextOverride(otherLeader, reportId,
                        new ReportPublicationTextOverrideRequest("summary", Action.HIDE)),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        assertError(() -> service.deleteTextOverride(otherLeader, reportId, "summary"),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        assertError(() -> service.deleteTextOverride(participant, reportId, "summary"),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        assertError(() -> service.saveTextOverride(leader, 999_999_999L,
                        new ReportPublicationTextOverrideRequest("summary", Action.HIDE)),
                ErrorCode.REPORT_NOT_FOUND);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM report_publication_text_override WHERE report_id IN (?, ?)",
                Long.class, reportId, otherReport)).isZero();
    }

    @Test
    void BE010_비활성_회원_제재_회원_생성_미완료_리포트는_가리지_못한다() {
        seed("임장 리포트", "관리실 010-1234-5678로 연락");
        Member withdrawn = mock(Member.class);
        when(withdrawn.getStatus()).thenReturn(MemberStatus.WITHDRAWN);
        when(members.findById(leader)).thenReturn(Optional.of(withdrawn));
        assertError(() -> hide("summary"), ErrorCode.MEMBER_NOT_FOUND);
        assertError(() -> service.deleteTextOverride(leader, reportId, "summary"), ErrorCode.MEMBER_NOT_FOUND);
        long withdrawnReport = reportId;

        seed("임장 리포트", "관리실 010-1234-5678로 연락");
        doThrow(new BusinessException(ErrorCode.UGC_RULES_AGREEMENT_REQUIRED)).when(ugcRules).requireWritable(leader);
        assertError(() -> hide("summary"), ErrorCode.UGC_RULES_AGREEMENT_REQUIRED);
        long sanctionedReport = reportId;

        seed("임장 리포트", "관리실 010-1234-5678로 연락");
        jdbc.update("UPDATE report SET status = 'FAILED', progress_stage = NULL, completed_at = NULL, "
                + "result_json = NULL WHERE id = ?", reportId);
        assertError(() -> hide("summary"), ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM report_publication_text_override WHERE report_id IN (?, ?, ?)",
                Long.class, withdrawnReport, sanctionedReport, reportId)).isZero();
    }

    @Test
    void BE010_라벨과_참여자_의견도_키로_가리고_공개본_나머지는_그대로다() {
        seed("임장 리포트", "요약");
        jdbc.update("UPDATE report SET result_json = ?::jsonb WHERE id = ?",
                RESULT_JSON.formatted("임장 리포트", "요약")
                        .replace("\"label\": \"조용함\"", "\"label\": \"101동 1203호 조용함\"")
                        .replace("\"summary\": \"조용해요\"", "\"summary\": \"010-2222-3333로 연락 주세요\""),
                reportId);
        consentAll();
        assertThat(service.preview(leader, reportId).textRisks())
                .extracting(ReportPublicationPreviewResponse.TextRisk::fieldKey)
                .containsExactly("topPositiveFeatures.0.label", "categories.0.participantOpinions.0.summary");

        hide("topPositiveFeatures.0.label");
        hide("categories.0.participantOpinions.0.summary");
        ReportPublicationResponse published = service.publish(leader, reportId);

        assertThat(published.content().topPositiveFeatures().get(0).label())
                .isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
        assertThat(published.content().topPositiveFeatures().get(0).summary()).isEqualTo("밤에도 조용합니다");
        assertThat(published.content().categories().get(0).participantOpinions().get(0).summary())
                .isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
        assertThat(published.content().categories().get(0).participantOpinions().get(0).participantLabel())
                .isEqualTo("참여자 1");
        assertThat(published.content().categories().get(0).summary()).isEqualTo("소음이 적습니다");
    }

    @Test
    void BE010_공개_중에_가림을_바꿔도_살아_있는_공개본은_그대로고_철회_후_재공개에_반영된다() {
        seed("임장 리포트", "관리실 010-1234-5678로 연락");
        consentAll();
        hide("summary");
        ReportPublicationResponse first = service.publish(leader, reportId);

        service.deleteTextOverride(leader, reportId, "summary");
        assertThat(service.get(outsider, first.publicationId()).content().summary())
                .isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
        assertThat(service.publish(leader, reportId).publicationId()).isEqualTo(first.publicationId());

        service.withdraw(leader, reportId);
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_TEXT_RISK);
        hide("summary");
        ReportPublicationResponse second = service.publish(leader, reportId);
        assertThat(second.version()).isEqualTo(2);
        assertThat(second.content().summary()).isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
    }

    @Test
    void BE010_가림은_덮어쓰고_되돌릴_수_있으며_원본_문장이_바뀌면_적용하지_않는다() {
        seed("임장 리포트", "관리실 010-1234-5678로 연락");
        consentAll();
        hide("summary");
        hide("summary");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM report_publication_text_override WHERE report_id = ?", Long.class, reportId))
                .isEqualTo(1L);
        assertThat(service.preview(leader, reportId).textRiskCount()).isZero();

        service.deleteTextOverride(leader, reportId, "summary");
        service.deleteTextOverride(leader, reportId, "summary");
        assertThat(service.preview(leader, reportId).textRiskCount()).isEqualTo(1);
        assertThat(service.preview(leader, reportId).hiddenTextFieldKeys()).isEmpty();

        hide("summary");
        assertThat(service.preview(leader, reportId).hiddenTextFieldKeys()).containsExactly("summary");
        jdbc.update("UPDATE report SET result_json = ?::jsonb WHERE id = ?",
                RESULT_JSON.formatted("임장 리포트", "관리실 010-9999-0000로 연락"), reportId);
        ReportPublicationPreviewResponse changed = service.preview(leader, reportId);
        assertThat(changed.textRisks())
                .extracting(ReportPublicationPreviewResponse.TextRisk::fieldKey).containsExactly("summary");
        // 원본 문장이 바뀌어 적용되지 않는 가림은 되돌리기 대상에 넣지 않는다.
        assertThat(changed.hiddenTextFieldKeys()).isEmpty();
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_TEXT_RISK);
    }

    @Test
    void BE010이_이미_가린_치환_문구는_위험으로_보지_않는다() {
        seed("임장 리포트", "관리실 [연락처 비공개], 문의 [이메일 비공개], 101동 [호수 비공개]");
        consentAll();

        assertThat(service.preview(leader, reportId).textRiskCount()).isZero();
        assertThat(service.publish(leader, reportId).content().summary()).contains("[연락처 비공개]");
    }

    @Test
    void 생성에_실패했거나_스터디가_취소된_리포트는_공개할_수_없다() {
        consentAll();
        jdbc.update("UPDATE study SET canceled_at = now() WHERE id = ?", studyId);
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);

        seed("임장 리포트", "요약");
        consentAll();
        jdbc.update("UPDATE report SET status = 'FAILED', progress_stage = NULL, completed_at = NULL, "
                + "result_json = NULL WHERE id = ?", reportId);
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
    }

    @Test
    void 작성자가_승인한_최신_READY_사본만_공개하고_나머지는_사유별로_센다() {
        long approved = photo(participant, "READY");
        long notApproved = photo(participant, "READY");
        photo(participant, "REVIEW_REQUIRED");
        photo(leader, "FAILED");
        long reprocessed = photo(participant, "READY");
        consentAll();

        long approvedCopy = latestDerivative(approved);
        service.approvePhoto(participant, reportId, approved, approvedCopy);
        service.approvePhoto(participant, reportId, approved, approvedCopy);
        service.approvePhoto(participant, reportId, reprocessed, latestDerivative(reprocessed));
        addDerivative(reprocessed, 2, "PENDING");

        assertError(() -> service.approvePhoto(leader, reportId, notApproved, latestDerivative(notApproved)),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        long staleCopy = jdbc.queryForObject("SELECT id FROM file_derivative WHERE source_file_id = "
                + "(SELECT photo_file_id FROM field_record WHERE id = ?) AND version = 1", Long.class, reprocessed);
        assertError(() -> service.approvePhoto(participant, reportId, reprocessed, staleCopy),
                ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);

        ReportPublicationPreviewResponse preview = service.preview(participant, reportId);
        assertThat(preview.myPhotos()).hasSize(4);
        assertThat(preview.myPhotos().get(0).previewUrl()).startsWith("https://media.test/");

        ReportPublicationResponse published = service.publish(leader, reportId);

        assertThat(published.photos()).singleElement().satisfies(view -> {
            assertThat(view.photoId()).isEqualTo(approvedCopy);
            assertThat(view.category()).isEqualTo("NOISE");
            assertThat(view.url()).startsWith("https://media.test/");
        });
        assertThat(published.excludedPhotos()).containsExactlyInAnyOrder(
                new ExcludedPhoto(ExclusionReason.MASKING_PENDING, 1),
                new ExcludedPhoto(ExclusionReason.MASKING_REVIEW_REQUIRED, 1),
                new ExcludedPhoto(ExclusionReason.MASKING_FAILED, 1),
                new ExcludedPhoto(ExclusionReason.NOT_APPROVED, 1)
        );
    }

    /** S15P31F104-51(AI-012) 챗봇이 쓰는 공개 사진 조회: 승인된 최신 READY 사본만, 철회·재처리·다른 단지는 제외한다. */
    @Test
    void 챗봇_공개_사진은_살아_있는_공개본의_승인된_사본만_내보내고_철회되면_빠진다() {
        ChatbotPublicPhotoRepository chatbotPhotos = new ChatbotPublicPhotoRepository(jdbcClient);
        long approved = photo(participant, "READY");
        photo(participant, "READY");
        consentAll();
        long copy = latestDerivative(approved);
        service.approvePhoto(participant, reportId, approved, copy);
        long apartmentId = jdbc.queryForObject("SELECT apartment_id FROM report WHERE id = ?", Long.class, reportId);

        assertThat(chatbotPhotos.findServableByApartment(apartmentId)).isEmpty();

        service.publish(leader, reportId);

        assertThat(chatbotPhotos.findServableByApartment(apartmentId)).singleElement().satisfies(found -> {
            assertThat(found.derivativeId()).isEqualTo(copy);
            assertThat(found.category()).isEqualTo("NOISE");
            assertThat(found.reportId()).isEqualTo(reportId);
            assertThat(found.visitedOn()).isNotNull();
        });
        assertThat(chatbotPhotos.findServableByDerivativeIds(apartmentId, java.util.List.of(copy))).hasSize(1);
        assertThat(chatbotPhotos.findServableByApartment(apartmentId + 9_999)).isEmpty();

        jdbc.update("UPDATE file_derivative SET status = 'FAILED' WHERE id = ?", copy);
        assertThat(chatbotPhotos.findServableByDerivativeIds(apartmentId, java.util.List.of(copy))).isEmpty();
        jdbc.update("UPDATE file_derivative SET status = 'READY' WHERE id = ?", copy);
        assertThat(chatbotPhotos.findServableByApartment(apartmentId)).hasSize(1);

        service.revokePhotoApproval(participant, reportId, approved);

        assertThat(chatbotPhotos.findServableByApartment(apartmentId)).isEmpty();
        assertThat(chatbotPhotos.findServableByDerivativeIds(apartmentId, java.util.List.of(copy))).isEmpty();
    }

    /**
     * S15P31F104-51(AI-012) 질문 → 사진 선택 → 저장된 참조 → 조회 때 URL 발급 → 철회까지 실제 DB로 잇는다.
     * 체크리스트 분류는 실제 앱이 저장하는 한글 이름("주차")이다(위 테스트의 'NOISE'는 매처와 결합되지 않는다).
     */
    @Test
    void 챗봇은_한글_분류_사진을_질문_주제로_골라_사본_URL만_내보내고_철회되면_이전_대화에서도_뺀다() {
        jdbc.update("UPDATE checklist_item SET category = '주차' WHERE id = ?", itemId);
        MediaAccessUrlProvider chatbotUrls = mock(MediaAccessUrlProvider.class);
        when(chatbotUrls.issueAll(any())).thenAnswer(invocation -> ((Collection<Long>) invocation.getArgument(0))
                .stream()
                .collect(Collectors.toMap(Function.identity(),
                        id -> new MediaAccessUrl("https://media.test/copy/" + id, Instant.parse("2026-11-02T09:05:00Z")))));
        ChatbotPublicPhotoService photos = new ChatbotPublicPhotoService(
                new ChatbotPublicPhotoRepository(jdbcClient),
                chatbotUrls,
                new ChatbotPhotoProperties(4),
                new ObjectMapper().findAndRegisterModules()
        );
        long approved = photo(participant, "READY");
        long originalFileId = jdbc.queryForObject(
                "SELECT photo_file_id FROM field_record WHERE id = ?", Long.class, approved);
        consentAll();
        long copy = latestDerivative(approved);
        long copyFileId = jdbc.queryForObject(
                "SELECT derivative_file_id FROM file_derivative WHERE id = ?", Long.class, copy);
        service.approvePhoto(participant, reportId, approved, copy);
        service.publish(leader, reportId);
        long apartmentId = jdbc.queryForObject("SELECT apartment_id FROM report WHERE id = ?", Long.class, reportId);

        String refs = photos.selectRefsJson(apartmentId, "주차장 사진 보여줘");

        assertThat(refs).contains("\"derivativeId\":" + copy).contains("주차");
        assertThat(photos.selectRefsJson(apartmentId, "놀이터 사진 있어?")).isNull();
        assertThat(photos.selectRefsJson(apartmentId, "주차 여유는 어때?")).isNull();

        long messageId = 77L;
        java.util.Map<Long, java.util.List<ChatbotMessageListResponse.PhotoBody>> shown =
                photos.resolveAll(apartmentId, java.util.Map.of(messageId, refs));

        assertThat(shown.get(messageId)).singleElement().satisfies(body -> {
            assertThat(body.photoId()).isEqualTo(copy);
            assertThat(body.url()).isEqualTo("https://media.test/copy/" + copyFileId);
            assertThat(copyFileId).isNotEqualTo(originalFileId);
            assertThat(body.category()).isEqualTo("주차");
            assertThat(body.reportId()).isEqualTo(reportId);
            assertThat(body.apartmentId()).isEqualTo(apartmentId);
        });
        assertThat(photos.resolveAll(apartmentId + 9_999, java.util.Map.of(messageId, refs)).get(messageId)).isEmpty();

        service.revokePhotoApproval(participant, reportId, approved);

        assertThat(photos.resolveAll(apartmentId, java.util.Map.of(messageId, refs)).get(messageId)).isEmpty();
        assertThat(photos.selectRefsJson(apartmentId, "주차장 사진 보여줘")).isNull();
    }

    @Test
    void 공개_뒤_사본이_내려가면_그_사진은_빠지고_UNAVAILABLE로_센다() {
        long record = photo(participant, "READY");
        consentAll();
        long copy = latestDerivative(record);
        service.approvePhoto(participant, reportId, record, copy);
        long publicationId = service.publish(leader, reportId).publicationId();

        jdbc.update("UPDATE file_derivative SET status = 'FAILED' WHERE id = ?", copy);
        ReportPublicationResponse after = service.get(outsider, publicationId);

        assertThat(after.photos()).isEmpty();
        assertThat(after.excludedPhotos()).containsExactly(new ExcludedPhoto(ExclusionReason.UNAVAILABLE, 1));
    }

    /** 사본 파일이 만료돼(작성자 파기 등) URL이 안 나오면 url null 사진을 내보내지 않고 UNAVAILABLE로 센다. */
    @Test
    void 사본_URL을_발급하지_못한_사진은_빠지고_UNAVAILABLE로_센다() {
        long record = photo(participant, "READY");
        consentAll();
        long copy = latestDerivative(record);
        service.approvePhoto(participant, reportId, record, copy);
        long publicationId = service.publish(leader, reportId).publicationId();

        doReturn(java.util.Map.of()).when(urls).issueAll(any());
        ReportPublicationResponse after = service.get(outsider, publicationId);

        assertThat(after.photos()).isEmpty();
        assertThat(after.excludedPhotos()).containsExactly(new ExcludedPhoto(ExclusionReason.UNAVAILABLE, 1));
    }

    /** S15P31F104-284(FE-047): 리포트 상세는 살아 있는 공개본의 승인된 비식별 사본만 받고, 철회·삭제되면 받지 않는다. */
    @Test
    void 리포트_상세용_공개본은_공개_뒤에만_있고_철회되거나_스터디가_삭제되면_비어_있다() {
        long approved = photo(participant, "READY");
        photo(participant, "READY");
        consentAll();
        long approvedCopy = latestDerivative(approved);
        service.approvePhoto(participant, reportId, approved, approvedCopy);

        assertThat(service.findLiveForReport(reportId)).isEmpty();

        long publicationId = service.publish(leader, reportId).publicationId();

        assertThat(service.findLiveForReport(reportId)).hasValueSatisfying(live -> {
            assertThat(live.publicationId()).isEqualTo(publicationId);
            assertThat(live.photos()).singleElement().satisfies(view -> {
                assertThat(view.photoId()).isEqualTo(approvedCopy);
                assertThat(view.url()).startsWith("https://media.test/");
            });
        });

        service.withdraw(leader, reportId);
        assertThat(service.findLiveForReport(reportId)).isEmpty();

        service.publish(leader, reportId);
        assertThat(service.findLiveForReport(reportId)).isPresent();
        jdbc.update("UPDATE study SET deleted_at = now() WHERE id = ?", studyId);
        assertThat(service.findLiveForReport(reportId)).isEmpty();
    }

    @Test
    void 원본_스터디가_삭제되면_공개본도_조회되지_않는다() {
        consentAll();
        long publicationId = service.publish(leader, reportId).publicationId();

        jdbc.update("UPDATE study SET deleted_at = now() WHERE id = ?", studyId);

        assertError(() -> service.get(outsider, publicationId), ErrorCode.REPORT_NOT_FOUND);
    }

    @Test
    void 스터디장이_철회하면_조회가_막히고_다시_공개하면_새_버전이_된다() {
        consentAll();
        long first = service.publish(leader, reportId).publicationId();

        assertError(() -> service.withdraw(participant, reportId), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        service.withdraw(leader, reportId);
        service.withdraw(leader, reportId);

        assertError(() -> service.get(outsider, first), ErrorCode.REPORT_NOT_FOUND);
        assertThat(service.preview(leader, reportId).publicationId()).isNull();
        assertThat(jdbc.queryForMap("SELECT status, withdraw_reason, withdrawn_by FROM report_publication WHERE id = ?",
                first))
                .containsEntry("status", "WITHDRAWN")
                .containsEntry("withdraw_reason", "LEADER")
                .containsEntry("withdrawn_by", leader);

        ReportPublicationResponse second = service.publish(leader, reportId);
        assertThat(second.publicationId()).isNotEqualTo(first);
        assertThat(second.version()).isEqualTo(2);
    }

    /**
     * BE-013(S15P31F104-37): 공개본 생성·철회·재공개는 기존 요약 경로(자동 게시글·RAG)를 바꾸지 않는다(PM-001 기존 정책 2·D4).
     * 신규 공개본 내용이 그 경로로 새어 나가거나, 공개본마다 자동 게시글이 늘어나지 않는다.
     */
    @Test
    void 공개본을_만들고_철회하고_다시_공개해도_기존_자동_게시글과_RAG는_그대로다() {
        long apartmentId = jdbc.queryForObject("SELECT apartment_id FROM report WHERE id = ?", Long.class, reportId);
        long postId = jdbc.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content, status, is_auto_report, report_id, apartment_id,
                                  view_count, created_at, updated_at)
                VALUES ('INFORMATION', NULL, '기존 자동 글', '기존 요약', 'ACTIVE', TRUE, ?, ?, 0, now(), now())
                RETURNING id
                """, Long.class, reportId, apartmentId);
        jdbc.update("""
                INSERT INTO apartment_rag_document (apartment_id, source_type, source_id, content, reindex_key)
                VALUES (?, 'REPORT', ?, '기존 요약 청크', ?)
                """, apartmentId, reportId, "report:" + reportId + ":summary");
        consentAll();

        service.publish(leader, reportId);
        service.withdraw(leader, reportId);
        service.publish(leader, reportId);

        assertThat(jdbc.queryForMap("SELECT title, content, status FROM post WHERE id = ?", postId))
                .containsEntry("title", "기존 자동 글")
                .containsEntry("content", "기존 요약")
                .containsEntry("status", "ACTIVE");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM post WHERE report_id = ? AND is_auto_report = TRUE", Long.class, reportId))
                .isEqualTo(1L);
        assertThat(jdbc.queryForList(
                "SELECT content FROM apartment_rag_document WHERE source_type = 'REPORT' AND source_id = ?",
                String.class, reportId))
                .containsExactly("기존 요약 청크");
    }

    @Test
    void 작성자가_동의를_철회하면_공개본이_내려가고_다시_동의할_때까지_공개할_수_없다() {
        consentAll();
        long publicationId = service.publish(leader, reportId).publicationId();

        assertError(() -> service.revokeConsent(outsider, reportId), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        service.revokeConsent(participant, reportId);
        service.revokeConsent(participant, reportId);

        assertError(() -> service.get(outsider, publicationId), ErrorCode.REPORT_NOT_FOUND);
        assertThat(jdbc.queryForObject("SELECT withdraw_reason FROM report_publication WHERE id = ?",
                String.class, publicationId)).isEqualTo("CONSENT_REVOKED");
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_CONSENT_MISSING);
    }

    @Test
    void 공개본에_들어간_사진의_승인을_철회하면_내려가고_재공개하면_그_사진이_빠진다() {
        long record = photo(participant, "READY");
        long other = photo(participant, "READY");
        consentAll();
        long copy = latestDerivative(record);
        service.approvePhoto(participant, reportId, record, copy);
        long first = service.publish(leader, reportId).publicationId();

        // 공개본에 없는 사진의 승인 철회는 공개본을 건드리지 않는다.
        service.revokePhotoApproval(participant, reportId, other);
        assertThat(service.get(outsider, first).photos()).hasSize(1);

        assertError(() -> service.revokePhotoApproval(leader, reportId, record), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        service.revokePhotoApproval(participant, reportId, record);

        assertError(() -> service.get(outsider, first), ErrorCode.REPORT_NOT_FOUND);
        assertThat(jdbc.queryForObject("SELECT withdraw_reason FROM report_publication WHERE id = ?",
                String.class, first)).isEqualTo("PHOTO_REVOKED");
        ReportPublicationResponse republished = service.publish(leader, reportId);
        assertThat(republished.photos()).isEmpty();
        assertThat(republished.excludedPhotos()).containsExactly(new ExcludedPhoto(ExclusionReason.NOT_APPROVED, 2));
    }

    /** AI-006: 사진 한 장을 여러 항목에 적용하면 사진 기록이 항목 수만큼 생기지만 공개·집계·승인은 한 장이다. */
    @Test
    void 같은_사진을_여러_항목에_적용해도_한_번만_승인하면_한_장으로_공개되고_다른_기록의_메모는_나가지_않는다() {
        long sharedFile = file(participant);
        long first = record(participant, "PHOTO", null, sharedFile);
        long second = photoRecordOn(item("PARKING"), sharedFile);
        photoRecordOn(item("SECURITY"), sharedFile);
        addDerivative(first, 1, "READY");
        record(participant, "TEXT", "승인하지 않은 기록에 붙은 메모", null);
        long otherPhoto = photo(participant, "READY");
        consentAll();
        long copy = latestDerivative(first);

        ReportPublicationPreviewResponse before = service.preview(participant, reportId);
        assertThat(before.myPhotos()).extracting(ReportPublicationPreviewResponse.MyPhoto::fieldRecordId)
                .containsExactly(first, otherPhoto);
        assertThat(before.includedPhotoCount()).isZero();
        assertThat(before.excludedPhotos()).containsExactly(new ExcludedPhoto(ExclusionReason.NOT_APPROVED, 2));

        // 첫 기록이 아닌 기록으로 한 번만 승인해도 그 사진은 승인된 것이고, 승인한 기록이 대표가 된다.
        service.approvePhoto(participant, reportId, second, copy);

        ReportPublicationPreviewResponse after = service.preview(participant, reportId);
        assertThat(after.myPhotos()).extracting(ReportPublicationPreviewResponse.MyPhoto::fieldRecordId)
                .containsExactly(second, otherPhoto);
        assertThat(after.myPhotos().get(0).category()).isEqualTo("PARKING");
        assertThat(after.myPhotos().get(0).approved()).isTrue();
        assertThat(after.myPhotos().get(1).approved()).isFalse();
        assertThat(after.includedPhotoCount()).isEqualTo(1);
        assertThat(after.excludedPhotos()).containsExactly(new ExcludedPhoto(ExclusionReason.NOT_APPROVED, 1));

        ReportPublicationResponse published = service.publish(leader, reportId);

        // 분류는 첫 기록(NOISE)이 아니라 작성자가 승인한 기록의 분류다.
        assertThat(published.photos()).singleElement().satisfies(view -> {
            assertThat(view.photoId()).isEqualTo(copy);
            assertThat(view.category()).isEqualTo("PARKING");
        });
        assertThat(published.excludedPhotos()).containsExactly(new ExcludedPhoto(ExclusionReason.NOT_APPROVED, 1));
        assertThat(jdbc.queryForObject(
                "SELECT jsonb_array_length(content_json -> 'photos') FROM report_publication WHERE id = ?",
                Integer.class, published.publicationId())).isEqualTo(1);
        String contentJson = jdbc.queryForObject(
                "SELECT content_json::text FROM report_publication WHERE id = ?", String.class,
                published.publicationId());
        assertThat(contentJson).doesNotContain("승인하지 않은 기록에 붙은 메모", SECRET_MEMO, "fieldRecordId");
    }

    @Test
    void 같은_사진의_승인은_어느_기록으로_철회해도_사진_전체가_철회되고_공개본이_내려간다() {
        long sharedFile = file(participant);
        long first = record(participant, "PHOTO", null, sharedFile);
        long second = record(participant, "PHOTO", null, sharedFile);
        long third = record(participant, "PHOTO", null, sharedFile);
        addDerivative(first, 1, "READY");
        consentAll();
        long copy = latestDerivative(first);
        service.approvePhoto(participant, reportId, first, copy);
        service.approvePhoto(participant, reportId, second, copy);
        long live = service.publish(leader, reportId).publicationId();
        assertThat(service.get(outsider, live).photos()).hasSize(1);

        assertError(() -> service.revokePhotoApproval(leader, reportId, third), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        // 승인한 적 없는 세 번째 기록으로 철회해도 같은 사진의 승인이 모두 지워진다.
        service.revokePhotoApproval(participant, reportId, third);

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM report_publication_photo_approval WHERE derivative_id = ?", Long.class, copy))
                .isZero();
        assertError(() -> service.get(outsider, live), ErrorCode.REPORT_NOT_FOUND);
        assertThat(jdbc.queryForObject("SELECT withdraw_reason FROM report_publication WHERE id = ?",
                String.class, live)).isEqualTo("PHOTO_REVOKED");
        assertThat(service.preview(participant, reportId).myPhotos()).singleElement()
                .satisfies(photo -> assertThat(photo.approved()).isFalse());
        ReportPublicationResponse republished = service.publish(leader, reportId);
        assertThat(republished.photos()).isEmpty();
        assertThat(republished.excludedPhotos()).containsExactly(new ExcludedPhoto(ExclusionReason.NOT_APPROVED, 1));
    }

    @Test
    void 여러_기록을_승인했으면_분류는_승인한_기록_중_가장_먼저_만든_것이고_하나를_지워도_남은_승인으로_공개된다() {
        long sharedFile = file(participant);
        long first = record(participant, "PHOTO", null, sharedFile);
        long second = photoRecordOn(item("PARKING"), sharedFile);
        long third = photoRecordOn(item("SECURITY"), sharedFile);
        addDerivative(first, 1, "READY");
        consentAll();
        long copy = latestDerivative(first);
        // 승인한 순서와 상관없이 승인한 기록 중 기록 ID가 가장 작은 것이 기준이다.
        service.approvePhoto(participant, reportId, third, copy);
        service.approvePhoto(participant, reportId, second, copy);

        assertThat(service.preview(participant, reportId).myPhotos()).singleElement().satisfies(photo -> {
            assertThat(photo.fieldRecordId()).isEqualTo(second);
            assertThat(photo.category()).isEqualTo("PARKING");
            assertThat(photo.approved()).isTrue();
        });

        // 승인한 기록 하나를 지워도 다른 승인한 기록이 살아 있으면 그 사진은 계속 승인 상태다.
        jdbc.update("UPDATE field_record SET deleted_at = now() WHERE id = ?", second);

        ReportPublicationPreviewResponse preview = service.preview(participant, reportId);
        assertThat(preview.myPhotos()).singleElement().satisfies(photo -> {
            assertThat(photo.fieldRecordId()).isEqualTo(third);
            assertThat(photo.category()).isEqualTo("SECURITY");
            assertThat(photo.approved()).isTrue();
        });
        assertThat(preview.includedPhotoCount()).isEqualTo(1);
        assertThat(service.publish(leader, reportId).photos()).singleElement()
                .satisfies(view -> assertThat(view.category()).isEqualTo("SECURITY"));
    }

    @Test
    void 승인한_기록을_지우면_같은_사진의_남은_기록은_다시_승인해야_한다() {
        long sharedFile = file(participant);
        long first = record(participant, "PHOTO", null, sharedFile);
        long second = record(participant, "PHOTO", null, sharedFile);
        addDerivative(first, 1, "READY");
        consentAll();
        service.approvePhoto(participant, reportId, second, latestDerivative(first));
        assertThat(service.preview(participant, reportId).includedPhotoCount()).isEqualTo(1);

        jdbc.update("UPDATE field_record SET deleted_at = now() WHERE id = ?", second);

        ReportPublicationPreviewResponse preview = service.preview(participant, reportId);
        assertThat(preview.myPhotos()).singleElement().satisfies(photo -> {
            assertThat(photo.fieldRecordId()).isEqualTo(first);
            assertThat(photo.approved()).isFalse();
        });
        assertThat(preview.includedPhotoCount()).isZero();
    }

    @Test
    void 같은_사진이_여러_번_들어간_예전_공개본도_한_장으로_내보낸다() {
        long record = photo(participant, "READY");
        consentAll();
        long copy = latestDerivative(record);
        service.approvePhoto(participant, reportId, record, copy);
        long live = service.publish(leader, reportId).publicationId();
        jdbc.update("""
                UPDATE report_publication
                SET content_json = jsonb_set(content_json, '{photos}',
                        (content_json -> 'photos') || (content_json -> 'photos') || (content_json -> 'photos'))
                WHERE id = ?
                """, live);

        ReportPublicationResponse found = service.get(outsider, live);

        assertThat(found.photos()).singleElement()
                .satisfies(view -> assertThat(view.photoId()).isEqualTo(copy));
        assertThat(found.excludedPhotos()).isEmpty();

        jdbc.update("UPDATE file_derivative SET status = 'FAILED' WHERE id = ?", copy);
        assertThat(service.get(outsider, live).excludedPhotos())
                .containsExactly(new ExcludedPhoto(ExclusionReason.UNAVAILABLE, 1));
    }

    @Test
    void 철회_사유와_철회_정보는_함께_있어야_한다() {
        consentAll();
        long publicationId = service.publish(leader, reportId).publicationId();

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE report_publication SET status = 'WITHDRAWN' WHERE id = ?", publicationId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 리포트_완료_뒤_기록이_지워진_미동의_작성자도_동의_대상이다() {
        service.consent(leader, reportId);
        // 탈퇴 파기는 기록을 지우지 않고 deleted_at만 찍는다. 분석문에는 이미 그 기록이 들어가 있다.
        jdbc.update("UPDATE field_record SET deleted_at = now() + INTERVAL '1 minute' WHERE author_id = ?",
                participant);

        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_CONSENT_MISSING);

        // 리포트 완료 전에 지운 기록은 분석문에 들어가지 않았으므로 동의 대상이 아니다.
        jdbc.update("UPDATE field_record SET deleted_at = now() - INTERVAL '1 hour' WHERE author_id = ?",
                participant);
        assertThat(service.publish(leader, reportId).version()).isEqualTo(1);
    }

    @Test
    void 기록이_없는_참여자는_동의할_수_없고_동의를_지워도_공개본을_내리지_못한다() {
        long silent = member("silent");
        jdbc.update("""
                INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at, end_reason)
                VALUES (?, ?, 'ENDED', now() - INTERVAL '2 hours', now() - INTERVAL '1 hour', 'COMPLETED')
                """, sessionId, silent);
        consentAll();
        long publicationId = service.publish(leader, reportId).publicationId();

        assertError(() -> service.consent(silent, reportId), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        // 이전 규칙으로 남은 동의 행이 있어도 철회가 공개본을 내리지 않는다.
        jdbc.update("INSERT INTO report_publication_consent (report_id, member_id) VALUES (?, ?)", reportId, silent);
        service.revokeConsent(silent, reportId);

        assertThat(service.get(outsider, publicationId).publicationId()).isEqualTo(publicationId);
    }

    /** BE-027(PM-001 D7): 운영자가 숨긴 공개본은 공개 경로에서 빠지고, 철회 후 다시 공개해도 복구 전까지 막힌다. */
    @Test
    void 운영자가_숨긴_공개본은_공개_경로에서_빠지고_복구_전까지_다시_공개할_수_없다() {
        ModerationDecisionRepository moderation = new ModerationDecisionRepository(jdbcClient);
        ChatbotPublicPhotoRepository chatbotPhotos = new ChatbotPublicPhotoRepository(jdbcClient);
        long approved = photo(participant, "READY");
        consentAll();
        service.approvePhoto(participant, reportId, approved, latestDerivative(approved));
        long first = service.publish(leader, reportId).publicationId();
        long apartmentId = jdbc.queryForObject("SELECT apartment_id FROM report WHERE id = ?", Long.class, reportId);
        assertThat(chatbotPhotos.findServableByApartment(apartmentId)).hasSize(1);

        assertThat(moderation.applyContentAction(ContentReportTargetType.AI_REPORT, reportId, ModerationContentAction.HIDE))
                .isTrue();

        assertError(() -> service.get(outsider, first), ErrorCode.REPORT_NOT_FOUND);
        assertThat(service.findLiveForReport(reportId)).isEmpty();
        assertThat(service.preview(leader, reportId).publicationId()).isNull();
        assertThat(chatbotPhotos.findServableByApartment(apartmentId)).isEmpty();
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        assertThat(moderation.applyContentAction(ContentReportTargetType.AI_REPORT, reportId, ModerationContentAction.HIDE))
                .isFalse();

        service.withdraw(leader, reportId);
        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);

        assertThat(moderation.applyContentAction(ContentReportTargetType.AI_REPORT, reportId, ModerationContentAction.RESTORE))
                .isTrue();

        assertError(() -> service.get(outsider, first), ErrorCode.REPORT_NOT_FOUND);
        ReportPublicationResponse second = service.publish(leader, reportId);
        assertThat(second.version()).isEqualTo(2);
        assertThat(service.get(outsider, second.publicationId()).publicationId()).isEqualTo(second.publicationId());
        assertThat(chatbotPhotos.findServableByApartment(apartmentId)).hasSize(1);
    }

    @Test
    void 스터디가_취소되면_기존_공개본이_있어도_공개_요청은_409고_점검에도_공개본이_없다() {
        consentAll();
        service.publish(leader, reportId);
        jdbc.update("UPDATE study SET canceled_at = now() WHERE id = ?", studyId);

        assertError(() -> service.publish(leader, reportId), ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
        assertThat(service.preview(leader, reportId).publicationId()).isNull();
    }

    private void hide(String fieldKey) {
        service.saveTextOverride(leader, reportId, new ReportPublicationTextOverrideRequest(fieldKey, Action.HIDE));
    }

    private void consentAll() {
        service.consent(leader, reportId);
        service.consent(participant, reportId);
    }

    private void seed(String title, String summary) {
        long apartmentId = jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, 'BE011 단지', 127.0, 37.5) RETURNING id
                """, Long.class, "BE011-" + UUID.randomUUID());
        leader = member("leader");
        participant = member("participant");
        outsider = member("outsider");
        studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'goal', 5, 'be011', 'COMPLETED') RETURNING id
                """, Long.class, apartmentId, leader);
        sessionId = jdbc.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at, ended_at, ended_by_id, end_reason)
                VALUES (?, 'ENDED', now() - INTERVAL '2 hours', now() - INTERVAL '1 hour', ?, 'ALL_COMPLETED')
                RETURNING id
                """, Long.class, studyId, leader);
        for (long member : new long[]{leader, participant}) {
            jdbc.update("""
                    INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at, end_reason)
                    VALUES (?, ?, 'ENDED', now() - INTERVAL '2 hours', now() - INTERVAL '1 hour', 'COMPLETED')
                    """, sessionId, member);
        }
        long checklistId = jdbc.queryForObject(
                "INSERT INTO checklist (session_id, member_id, is_fallback) VALUES (?, ?, FALSE) RETURNING id",
                Long.class, sessionId, participant);
        itemId = jdbc.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, subtitle, display_order)
                VALUES (?, 'NOISE', '소음 확인', '부제', 1) RETURNING id
                """, Long.class, checklistId);
        record(leader, "TEXT", "조용한 편", null);
        record(participant, "TEXT", SECRET_MEMO, null);
        reportId = jdbc.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage,
                                    result_json, completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', ?::jsonb, now())
                RETURNING id
                """, Long.class, studyId, apartmentId, sessionId, RESULT_JSON.formatted(title, summary));
    }

    private long member(String role) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed,
                                    service_notification_agreed, ad_notification_agreed)
                VALUES (?, ?, FALSE, TRUE, FALSE) RETURNING id
                """, Long.class, "be011-" + role + "-" + suffix + "@test.local", "be011-" + suffix);
    }

    private long record(long author, String sourceType, String text, Long photoFileId) {
        return jdbc.queryForObject("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type, text_content,
                                          photo_file_id, client_request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, sessionId, itemId, author, sourceType, text, photoFileId,
                UUID.randomUUID().toString());
    }

    /** 참여자 체크리스트에 그 분류의 항목을 하나 더 만든다. */
    private long item(String category) {
        return jdbc.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, subtitle, display_order)
                SELECT checklist_id, ?, ?, '부제', (SELECT max(display_order) + 1 FROM checklist_item)
                FROM checklist_item WHERE id = ?
                RETURNING id
                """, Long.class, category, category + " 확인", itemId);
    }

    /** 참여자가 같은 사진 파일을 다른 항목에 적용해 만든 사진 기록. */
    private long photoRecordOn(long checklistItemId, long photoFileId) {
        return jdbc.queryForObject("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type, photo_file_id,
                                          client_request_id)
                VALUES (?, ?, ?, 'PHOTO', ?, ?) RETURNING id
                """, Long.class, sessionId, checklistItemId, participant, photoFileId, UUID.randomUUID().toString());
    }

    /** 사진 기록과 version 1 사본을 만든다. 반환값은 field_record ID. */
    private long photo(long author, String derivativeStatus) {
        long recordId = record(author, "PHOTO", null, file(author));
        addDerivative(recordId, 1, derivativeStatus);
        return recordId;
    }

    private void addDerivative(long recordId, int version, String status) {
        long sourceFileId = jdbc.queryForObject(
                "SELECT photo_file_id FROM field_record WHERE id = ?", Long.class, recordId);
        Long copyFileId = "PENDING".equals(status) ? null : file(leader);
        jdbc.update("""
                INSERT INTO file_derivative (source_file_id, derivative_file_id, derivative_kind, version, status)
                VALUES (?, ?, 'PUBLIC_REDACTED', ?, ?)
                """, sourceFileId, copyFileId, version, status);
    }

    private long latestDerivative(long recordId) {
        return jdbc.queryForObject("""
                SELECT d.id FROM file_derivative d JOIN field_record fr ON fr.photo_file_id = d.source_file_id
                WHERE fr.id = ? ORDER BY d.version DESC LIMIT 1
                """, Long.class, recordId);
    }

    private long file(long owner) {
        return jdbc.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, original_name, s3_key, content_type,
                                       size_bytes, upload_status)
                VALUES (?, ?, 'FIELD_PHOTO', 'photo.jpg', ?, 'image/jpeg', 100, 'COMPLETED') RETURNING id
                """, Long.class, owner, studyId, "field-photo/be011-" + UUID.randomUUID() + ".jpg");
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(expected);
    }
}
