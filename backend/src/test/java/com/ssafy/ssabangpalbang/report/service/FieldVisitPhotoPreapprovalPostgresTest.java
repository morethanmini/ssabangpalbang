package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.report.repository.ReportPhotoRedactionRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import com.ssafy.ssabangpalbang.moderation.text.AiOutputModerationPolicy;
import com.ssafy.ssabangpalbang.moderation.text.CommunityTextModerator;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.privacy.PublicTextResidualRiskDetector;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.report.dto.response.FieldVisitPhotoPreapprovalResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import jakarta.validation.Validation;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 리포트 생성 전 사진 공개 미리 승인. 진행 중인 임장에서 승인한 사진이 리포트가 생긴 뒤 공개 전 점검·공개에
 * 그대로 이어지는지 실제 PostgreSQL 쿼리(최신 사본 LATERAL 조회)로 확인한다. 참여 조건 자체는
 * FieldVisitAccessService 테스트가 맡아서 여기서는 통과·차단 두 경우만 흉내 낸다.
 */
@Tag("postgres")
@Testcontainers
class FieldVisitPhotoPreapprovalPostgresTest {

    private static final String RESULT_JSON = """
            {
              "title": "임장 리포트",
              "summary": "단지 동선이 편합니다",
              "metrics": {"totalChecklistItemCount": 1, "completedChecklistItemCount": 1,
                          "averageCompletionRate": 100.0, "fieldRecordCount": 3},
              "topPositiveFeatures": [],
              "topCautionFeatures": [],
              "commonOpinions": [],
              "conflictingOpinions": [],
              "categories": []
            }
            """;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbc;
    private static JdbcClient jdbcClient;

    private FieldVisitAccessService access;
    private FieldVisitPhotoPreapprovalService preapproval;
    private ReportPublicationService publication;
    private long leader;
    private long participant;
    private long apartmentId;
    private long studyId;
    private long sessionId;
    private long itemId;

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
        MemberRepository members = mock(MemberRepository.class);
        Member active = mock(Member.class);
        when(active.getStatus()).thenReturn(MemberStatus.ACTIVE);
        when(members.findById(anyLong())).thenReturn(Optional.of(active));
        MediaAccessUrlProvider urls = mock(MediaAccessUrlProvider.class);
        when(urls.issueAll(any())).thenAnswer(invocation -> ((Collection<Long>) invocation.getArgument(0)).stream()
                .collect(Collectors.toMap(Function.identity(),
                        id -> new MediaAccessUrl("https://media.test/" + id, Instant.parse("2026-11-09T02:00:00Z")))));
        ReportPublicationRepository repository = new ReportPublicationRepository(jdbcClient);
        seed();

        access = mock(FieldVisitAccessService.class);
        FieldSession session = mock(FieldSession.class);
        when(session.getId()).thenReturn(sessionId);
        when(access.requirePhotoPreapprovalParticipation(eq(studyId), anyLong(), anyBoolean()))
                .thenReturn(new FieldVisitParticipation(session, null));

        preapproval = new FieldVisitPhotoPreapprovalService(members, access, repository, urls,
                new ReportPhotoRedactionRepository(jdbcClient), mock(ReportPhotoRedactionService.class));
        publication = new ReportPublicationService(
                members,
                repository,
                new ObjectMapper().findAndRegisterModules(),
                Validation.buildDefaultValidatorFactory().getValidator(),
                new PublicTextPrivacyInspector(),
                new PublicTextResidualRiskDetector(),
                urls,
                mock(UgcRulesAgreementService.class),
                new AiOutputModerationPolicy(new CommunityTextModerator(new PublicTextPrivacyInspector()))
        );
    }

    /** S15P31F104-289 사진 공개는 스터디장이 예/아니오 하나로 정한다. 사진 목록도 스터디장에게만 준다. */
    @Test
    void 스터디장에게만_전체_사진이_보이고_원본은_본인_사진만이며_사진_공개는_스터디장만_정한다() {
        long participantsReady = photo(participant, "READY");
        long participantsPending = photo(participant, "PENDING");
        long leadersReady = photo(leader, "READY");

        FieldVisitPhotoPreapprovalResponse forParticipant = preapproval.myPhotos(participant, studyId);
        assertThat(forParticipant.sessionId()).isEqualTo(sessionId);
        assertThat(forParticipant.photos()).isEmpty();
        assertThat(forParticipant.photosPublic()).isFalse();

        FieldVisitPhotoPreapprovalResponse forLeader = preapproval.myPhotos(leader, studyId);
        assertThat(forLeader.photos()).extracting(ReportPublicationPreviewResponse.MyPhoto::fieldRecordId)
                .containsExactly(participantsReady, participantsPending, leadersReady);
        assertThat(forLeader.photos().get(0).previewUrl()).startsWith("https://media.test/");
        assertThat(forLeader.photos().get(1).previewUrl()).isNull();
        // 다른 사람 사진은 원본을 주지 않는다.
        assertThat(forLeader.photos().get(0).originalUrl()).isNull();
        assertThat(forLeader.photos().get(1).originalUrl()).isNull();
        assertThat(forLeader.photos().get(2).originalUrl()).startsWith("https://media.test/");
        assertThat(forLeader.photos()).extracting(ReportPublicationPreviewResponse.MyPhoto::approved)
                .containsOnly(false);

        assertError(() -> preapproval.setPhotosPublic(participant, studyId, true),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        preapproval.setPhotosPublic(leader, studyId, true);
        preapproval.setPhotosPublic(leader, studyId, true);

        FieldVisitPhotoPreapprovalResponse after = preapproval.myPhotos(leader, studyId);
        assertThat(after.photosPublic()).isTrue();
        assertThat(after.photos()).extracting(ReportPublicationPreviewResponse.MyPhoto::approved)
                .containsExactly(true, false, true);
        assertThat(preapproval.myPhotos(participant, studyId).photosPublic()).isTrue();
    }

    @Test
    void 사진_공개를_켜면_공개하는_순간의_READY_사진이_모두_들어가고_끄면_공개본이_내려간다() {
        long participantsPhoto = photo(participant, "READY");
        long leadersPhoto = photo(leader, "READY");
        photo(participant, "PENDING");
        preapproval.setPhotosPublic(leader, studyId, true);
        // 스터디장이 정한 뒤에 찍은 사진도 공개하는 순간 READY면 들어간다.
        long laterPhoto = photo(participant, "READY");

        long reportId = endAndCreateReport();

        ReportPublicationPreviewResponse leaderPreview = publication.preview(leader, reportId);
        assertThat(leaderPreview.photosPublic()).isTrue();
        assertThat(leaderPreview.includedPhotoCount()).isEqualTo(3);
        assertThat(publication.preview(participant, reportId).myPhotos()).isEmpty();

        publication.consent(leader, reportId);
        publication.consent(participant, reportId);
        ReportPublicationResponse published = publication.publish(leader, reportId);
        assertThat(published.photos()).extracting(ReportPublicationResponse.PhotoView::photoId)
                .containsExactlyInAnyOrder(latestDerivative(participantsPhoto), latestDerivative(leadersPhoto),
                        latestDerivative(laterPhoto));
        long outsider = member("outsider");
        assertThat(publication.get(outsider, published.publicationId()).photos())
                .containsExactlyElementsOf(published.photos());

        assertError(() -> publication.setPhotosPublic(participant, reportId, false),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        publication.setPhotosPublic(leader, reportId, false);
        assertError(() -> publication.get(outsider, published.publicationId()), ErrorCode.REPORT_NOT_FOUND);
        assertThat(publication.preview(leader, reportId).includedPhotoCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ALL_ENDED", "LEADER_FORCED", "MAJORITY_FORCED"})
    void 모든_종료_사유에서_사진_공개를_정하지_않으면_사진은_비공개다(String reason) {
        photo(participant, "READY");
        photo(leader, "READY");
        photo(participant, "PENDING");
        photo(participant, "REVIEW_REQUIRED");
        photo(participant, "FAILED");
        long reportId = endAndCreateReport();
        jdbc.update("UPDATE field_session SET end_reason = ? WHERE id = ?", reason, sessionId);
        publication.consent(leader, reportId);
        publication.consent(participant, reportId);
        ReportPublicationResponse published = publication.publish(leader, reportId);
        assertThat(publication.get(member("outsider"), published.publicationId()).photos()).isEmpty();
        assertThat(published.excludedPhotos().stream().mapToInt(photo -> photo.count()).sum()).isEqualTo(5);
    }

    /** S15P31F104-289 임장을 끝내기 전에 각자 기록 공개에 동의하면, 리포트가 생길 때 동의로 옮겨져 바로 공개된다. */
    @Test
    void 임장을_끝내기_전에_모두_기록_공개에_미리_동의하면_리포트가_생기자마자_사진과_함께_공개된다() {
        long leadersPhoto = photo(leader, "READY");
        preapproval.setPhotosPublic(leader, studyId, true);
        preapproval.setPublicationConsent(leader, studyId, true);
        preapproval.setPublicationConsent(participant, studyId, true);
        preapproval.setPublicationConsent(participant, studyId, false);
        assertThat(preapproval.myPhotos(participant, studyId).publicationConsented()).isFalse();
        preapproval.setPublicationConsent(participant, studyId, true);
        assertThat(preapproval.myPhotos(participant, studyId).publicationConsented()).isTrue();

        long reportId = endAndCreateReport();
        publication.applyPreConsents(reportId);
        ReportPublicationResponse published = publication.publishIfAllConsented(reportId).orElseThrow();

        assertThat(published.photos()).extracting(ReportPublicationResponse.PhotoView::photoId)
                .containsExactly(latestDerivative(leadersPhoto));
        assertThat(publication.preview(participant, reportId).consent().consentedCount()).isEqualTo(2);
    }

    @Test
    void 미리_동의하지_않은_작성자가_있으면_리포트가_생겨도_공개하지_않는다() {
        preapproval.setPublicationConsent(leader, studyId, true);

        long reportId = endAndCreateReport();
        publication.applyPreConsents(reportId);

        assertThat(publication.publishIfAllConsented(reportId)).isEmpty();
        assertThat(publication.preview(leader, reportId).blockers()).contains(ReportPublicationPreviewResponse.Blocker.CONSENT_MISSING);
    }

    @Test
    void 사진_공개를_켰다가_끄면_리포트에서도_비공개다() {
        photo(participant, "READY");
        preapproval.setPhotosPublic(leader, studyId, true);
        preapproval.setPhotosPublic(leader, studyId, false);

        long reportId = endAndCreateReport();

        ReportPublicationPreviewResponse preview = publication.preview(leader, reportId);
        assertThat(preview.photosPublic()).isFalse();
        assertThat(preview.includedPhotoCount()).isZero();
        assertThat(preview.myPhotos()).singleElement().satisfies(photo -> assertThat(photo.approved()).isFalse());
    }

    /** AI-006: 사진 한 장을 여러 항목에 적용해도 목록과 공개본에는 한 장이다. */
    @Test
    void 같은_사진을_여러_항목에_적용해도_목록과_공개에는_한_번만_나온다() {
        long sharedFile = file(participant);
        long first = record(participant, "PHOTO", null, sharedFile);
        record(participant, "PHOTO", null, sharedFile);
        record(participant, "PHOTO", null, sharedFile);
        addDerivative(first, 1, "READY");
        long other = photo(participant, "READY");

        assertThat(preapproval.myPhotos(leader, studyId).photos())
                .extracting(ReportPublicationPreviewResponse.MyPhoto::fieldRecordId)
                .containsExactly(first, other);

        preapproval.setPhotosPublic(leader, studyId, true);
        long reportId = endAndCreateReport();

        ReportPublicationPreviewResponse preview = publication.preview(leader, reportId);
        assertThat(preview.myPhotos()).hasSize(2);
        assertThat(preview.includedPhotoCount()).isEqualTo(2);
    }

    @Test
    void 스터디원은_사진을_확인하거나_조정할_수_없고_참여_조건이_안_되면_막힌다() {
        long leadersPhoto = photo(leader, "READY");
        assertError(() -> preapproval.review(participant, studyId, leadersPhoto),
                ErrorCode.REPORT_PUBLICATION_FORBIDDEN);

        when(access.requirePhotoPreapprovalParticipation(eq(studyId), eq(participant), anyBoolean()))
                .thenThrow(new BusinessException(ErrorCode.FIELD_VISIT_REPORT_LOCKED));
        assertError(() -> preapproval.myPhotos(participant, studyId), ErrorCode.FIELD_VISIT_REPORT_LOCKED);
    }

    private void seed() {
        apartmentId = jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, '사전 승인 단지', 127.0, 37.5) RETURNING id
                """, Long.class, "PRE-" + UUID.randomUUID());
        leader = member("leader");
        participant = member("participant");
        studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'goal', 5, 'preapproval', 'COMPLETED') RETURNING id
                """, Long.class, apartmentId, leader);
        sessionId = jdbc.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at)
                VALUES (?, 'IN_PROGRESS', now() - INTERVAL '1 hour') RETURNING id
                """, Long.class, studyId);
        for (long member : new long[]{leader, participant}) {
            jdbc.update("""
                    INSERT INTO field_participant (session_id, member_id, status, started_at)
                    VALUES (?, ?, 'IN_PROGRESS', now() - INTERVAL '1 hour')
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
        record(participant, "TEXT", "동선이 편함", null);
    }

    /** 임장이 끝나고 리포트가 만들어진 상태로 바꾼다. */
    private long endAndCreateReport() {
        jdbc.update("""
                UPDATE field_participant SET status = 'ENDED', ended_at = now(), end_reason = 'COMPLETED'
                WHERE session_id = ?
                """, sessionId);
        jdbc.update("""
                UPDATE field_session SET status = 'ENDED', ended_at = now(), ended_by_id = ?, end_reason = 'ALL_COMPLETED'
                WHERE id = ?
                """, leader, sessionId);
        return jdbc.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage,
                                    result_json, completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', ?::jsonb, now())
                RETURNING id
                """, Long.class, studyId, apartmentId, sessionId, RESULT_JSON);
    }

    private long member(String role) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed,
                                    service_notification_agreed, ad_notification_agreed)
                VALUES (?, ?, FALSE, TRUE, FALSE) RETURNING id
                """, Long.class, "pre-" + role + "-" + suffix + "@test.local", "pre-" + suffix);
    }

    private long record(long author, String sourceType, String text, Long photoFileId) {
        return jdbc.queryForObject("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type, text_content,
                                          photo_file_id, client_request_id)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, sessionId, itemId, author, sourceType, text, photoFileId,
                UUID.randomUUID().toString());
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
                """, Long.class, owner, studyId, "field-photo/pre-" + UUID.randomUUID() + ".jpg");
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(expected);
    }
}
