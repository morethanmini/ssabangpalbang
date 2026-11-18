package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSession;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitAccessService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldVisitParticipation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.deidentification.DeidentificationTaskService;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos;
import com.ssafy.ssabangpalbang.media.gateway.MediaGatewayClient;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoRedactionRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportPhotoReleaseRequest;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoRedactionResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPhotoReviewResponse;
import com.ssafy.ssabangpalbang.study.service.port.StudyNotificationPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * FE-004(S15P31F104-31) 작성자 추가 가림을 실제 PostgreSQL(Flyway 전체)·JPA로 확인한다.
 * 미디어 게이트웨이와 저장소 전송만 가짜로 둔다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.media.gateway.enabled=true",
        "ssabangpalbang.media.gateway.base-url=https://gateway.example",
        "ssabangpalbang.media.gateway.internal-token=gateway-token"
})
@ActiveProfiles("test")
@Testcontainers
class ReportPhotoRedactionPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    private final AtomicInteger uploadSeq = new AtomicInteger();

    @Autowired JdbcTemplate jdbc;
    @Autowired ReportPhotoRedactionService service;
    @Autowired DeidentificationTaskService deidTasks;
    @Autowired FieldVisitPhotoPreapprovalService preapproval;
    @MockitoBean FieldVisitAccessService fieldVisitAccess;

    @MockitoBean MediaGatewayClient gatewayClient;
    @MockitoBean PhotoRedactionStorageClient storage;
    @MockitoBean RefreshTokenStore refreshTokenStore;
    @MockitoBean StringRedisTemplate stringRedisTemplate;
    @MockitoBean StudyNotificationPort studyNotificationPort;

    private long author;
    private long other;
    private long studyId;
    private long reportId;
    private long recordId;
    private long sourceFileId;
    private long baseDerivativeId;
    private long sessionId;

    @BeforeEach
    void setUp() throws IOException {
        seed();
        when(gatewayClient.createDownloadUrl(eq(FileUsage.FIELD_PHOTO), anyString()))
                .thenAnswer(invocation -> new MediaGatewayClient.DownloadUrlResponse(
                        FileUsage.FIELD_PHOTO, invocation.getArgument(1),
                        "https://storage.test/" + invocation.getArgument(1), Instant.now().plusSeconds(300)));
        when(gatewayClient.createUploadUrl(eq(FileUsage.FIELD_PHOTO), anyString(), anyLong()))
                .thenAnswer(invocation -> new MediaGatewayClient.UploadUrlResponse(
                        FileUsage.FIELD_PHOTO, "pending/fe004/" + UUID.randomUUID() + "-" + uploadSeq.incrementAndGet() + ".jpg",
                        "https://storage.test/put", "PUT", Map.of("Content-Type", invocation.getArgument(1)),
                        invocation.getArgument(2), Instant.now().plusSeconds(300)));
        when(gatewayClient.verify(eq(FileUsage.FIELD_PHOTO), anyString(), anyString(), anyLong()))
                .thenAnswer(invocation -> new MediaGatewayClient.VerifyResponse(
                        true, FileUsage.FIELD_PHOTO,
                        invocation.getArgument(1, String.class).replace("pending/", "field-photo/"),
                        invocation.getArgument(2), invocation.getArgument(3), "\"manual-etag\""));
        when(storage.download(any())).thenReturn(png(120, 80));
    }

    @Test
    void 작성자는_원본과_READY_사본을_비교해_볼_수_있고_다른_참여자는_403이다() {
        ReportPhotoReviewResponse review = service.review(author, reportId, recordId);

        assertThat(review.derivativeId()).isEqualTo(baseDerivativeId);
        assertThat(review.derivativeVersion()).isEqualTo(1);
        assertThat(review.derivativeStatus()).isEqualTo(FileDerivativeStatus.READY);
        assertThat(review.originalUrl()).contains("source");
        assertThat(review.copyUrl()).contains("copy");
        assertThatThrownBy(() -> service.review(other, reportId, recordId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
    }

    @Test
    void 추가_가림은_새_READY_사본을_만들고_이전_승인을_지우며_공개본을_내린다() {
        ReportPhotoRedactionResponse response = service.redact(author, reportId, recordId, boxes(baseDerivativeId));

        assertThat(response.derivativeVersion()).isEqualTo(2);
        assertThat(response.derivativeStatus()).isEqualTo(FileDerivativeStatus.READY);
        assertThat(response.publicationWithdrawn()).isTrue();
        Map<String, Object> created = jdbc.queryForMap("""
                SELECT d.status, d.processor, d.version, f.upload_status, f.study_id, f.content_type
                FROM file_derivative d JOIN file_meta f ON f.id = d.derivative_file_id
                WHERE d.id = ?
                """, response.derivativeId());
        assertThat(created).containsEntry("status", "READY")
                .containsEntry("processor", ReportPhotoRedactionService.PROCESSOR)
                .containsEntry("upload_status", "COMPLETED")
                .containsEntry("study_id", studyId)
                .containsEntry("content_type", "image/jpeg");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM report_publication_photo_approval WHERE field_record_id = ?",
                Long.class, recordId)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT status || ':' || withdraw_reason FROM report_publication WHERE report_id = ?",
                String.class, reportId)).isEqualTo("WITHDRAWN:PHOTO_REVOKED");
        // GPU 비식별화 처리기가 가져갈 대기 작업을 남기지 않는다.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM file_derivative WHERE source_file_id = ? AND status = 'PENDING'",
                Long.class, sourceFileId)).isZero();
    }

    @Test
    void 이미_더_새_사본이_있으면_예전_사본_기준_요청은_409다() {
        ReportPhotoRedactionResponse first = service.redact(author, reportId, recordId, boxes(baseDerivativeId));

        assertThatThrownBy(() -> service.redact(author, reportId, recordId, boxes(baseDerivativeId)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);
        assertThat(service.redact(author, reportId, recordId, boxes(first.derivativeId())).derivativeVersion())
                .isEqualTo(3);
    }

    @Test
    void 확인_필요_사본은_가릴_곳_없음_확인으로_READY가_되고_새_버전은_없다() {
        jdbc.update("UPDATE file_derivative SET status = 'REVIEW_REQUIRED' WHERE id = ?", baseDerivativeId);

        ReportPhotoRedactionResponse response = service.redact(author, reportId, recordId,
                new ReportPhotoRedactionRequest(baseDerivativeId, List.of()));

        assertThat(response.derivativeId()).isEqualTo(baseDerivativeId);
        assertThat(response.derivativeStatus()).isEqualTo(FileDerivativeStatus.READY);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM file_derivative WHERE source_file_id = ?",
                Long.class, sourceFileId)).isOne();
    }

    @Test
    void 지운_사진_기록은_비교도_가림도_할_수_없다() {
        jdbc.update("UPDATE field_record SET deleted_at = now() WHERE id = ?", recordId);

        assertThatThrownBy(() -> service.review(author, reportId, recordId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_UNAVAILABLE);
    }

    @Test
    void 가림_조정_버튼은_자동으로_가린_READY_사본에_풀_수_있는_곳이_있고_아직_조정하지_않았을_때만_보인다() {
        assertThat(service.adjustable(baseDerivativeId, FileDerivativeStatus.READY))
                .as("직접 가린 사본(자동 가리기 기록 없음)").isFalse();

        autoRedactedBase();
        assertThat(service.adjustable(baseDerivativeId, FileDerivativeStatus.READY)).isTrue();
        assertThat(service.adjustable(baseDerivativeId, FileDerivativeStatus.PENDING)).isFalse();

        jdbc.update("UPDATE file_derivative SET detections = detections || '{\"release\":{}}'::jsonb WHERE id = ?",
                baseDerivativeId);
        assertThat(service.adjustable(baseDerivativeId, FileDerivativeStatus.READY)).as("이미 조정한 사본").isFalse();

        jdbc.update("""
                UPDATE file_derivative SET detections = ?::jsonb WHERE id = ?
                """, """
                {"faces":[{"box":[50,10,30,20],"score":0.95,"detector":"both","releasable":false,"releaseCheck":"none"}],
                 "plates":[],"reviewReasons":[]}
                """, baseDerivativeId);
        assertThat(service.adjustable(baseDerivativeId, FileDerivativeStatus.READY)).as("모두 제대로 가린 사본").isFalse();
        assertThat(service.adjustable(baseDerivativeId, FileDerivativeStatus.REVIEW_REQUIRED))
                .as("확인 필요 사본은 스터디장이 확인해야 하므로 항상").isTrue();
    }

    @Test
    void 리포트_생성_전에_확인_필요_사본을_잘_가려졌다고_확인하면_READY가_된다() {
        autoRedactedBase();
        jdbc.update("UPDATE file_derivative SET status = 'REVIEW_REQUIRED' WHERE id = ?", baseDerivativeId);
        jdbc.update("DELETE FROM report_publication WHERE report_id = ?", reportId);
        jdbc.update("DELETE FROM report WHERE id = ?", reportId);
        FieldSession session = mock(FieldSession.class);
        when(session.getId()).thenReturn(sessionId);
        when(fieldVisitAccess.requirePhotoPreapprovalParticipation(eq(studyId), anyLong(), anyBoolean()))
                .thenReturn(new FieldVisitParticipation(session, null));

        assertThatThrownBy(() -> preapproval.confirm(other, studyId, recordId, baseDerivativeId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
        assertThatThrownBy(() -> preapproval.confirm(author, studyId, recordId, baseDerivativeId + 999))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);

        ReportPhotoRedactionResponse response = preapproval.confirm(author, studyId, recordId, baseDerivativeId);

        assertThat(response.derivativeId()).isEqualTo(baseDerivativeId);
        assertThat(response.derivativeStatus()).isEqualTo(FileDerivativeStatus.READY);
        // 다시 눌러도 그대로 READY이고 새 사본은 없다.
        assertThat(preapproval.confirm(author, studyId, recordId, baseDerivativeId).derivativeStatus())
                .isEqualTo(FileDerivativeStatus.READY);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM file_derivative WHERE source_file_id = ?",
                Long.class, sourceFileId)).isOne();
    }

    @Test
    void 가리기_취소는_풀_수_있는_상자만_받아_원본에서_다시_가리는_GPU_작업을_만든다() {
        autoRedactedBase();
        withdrawPublication();

        ReportPhotoReviewResponse review = service.review(author, reportId, recordId);
        assertThat(review.detectedBoxes()).hasSize(3);
        assertThat(review.detectedBoxes().get(0).releasable()).isTrue();
        assertThat(review.detectedBoxes().get(1).releasable()).isFalse();
        assertThat(review.release()).isNull();

        assertThatThrownBy(() -> service.release(author, reportId, recordId, release(baseDerivativeId, "FACE", 1)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThatThrownBy(() -> service.release(other, reportId, recordId, release(baseDerivativeId, "FACE", 0)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);

        ReportPhotoRedactionResponse response = service.release(author, reportId, recordId,
                release(baseDerivativeId, "FACE", 0));

        assertThat(response.derivativeVersion()).isEqualTo(2);
        assertThat(response.derivativeStatus()).isEqualTo(FileDerivativeStatus.PENDING);
        String detections = jdbc.queryForObject(
                "SELECT detections::text FROM file_derivative WHERE id = ?", String.class, response.derivativeId());
        assertThat(detections).contains("\"requestedBy\": " + author).contains("\"baseDerivativeId\": " + baseDerivativeId)
                .contains("\"kind\": \"FACE\"").contains("[10, 10, 30, 20]").doesNotContain("[50, 10, 30, 20]");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM report_publication_photo_approval WHERE field_record_id = ?",
                Long.class, recordId)).isZero();
        ReportPhotoReviewResponse pending = service.review(author, reportId, recordId);
        assertThat(pending.release().pending()).isTrue();
        assertThat(pending.detectedBoxes()).isEmpty();
        assertThat(pending.redactable()).isFalse();
        // 처리 중에는 원본이 아니라 요청할 때 보던 1차 가린 사본을 보여 준다.
        assertThat(pending.copyUrl()).contains("copy.jpg").doesNotContain("source");
    }

    @Test
    void 공개_중인_사진은_가리기_취소를_막는다() {
        autoRedactedBase();

        assertThatThrownBy(() -> service.release(author, reportId, recordId, release(baseDerivativeId, "FACE", 0)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PHOTO_RELEASE_PUBLISHED);
    }

    @Test
    void 추가_가림으로_만든_사본은_가리기_취소_대상이_아니다() {
        withdrawPublication();
        ReportPhotoRedactionResponse manual = service.redact(author, reportId, recordId, boxes(baseDerivativeId));

        assertThat(service.review(author, reportId, recordId).detectedBoxes()).isEmpty();
        assertThatThrownBy(() -> service.release(author, reportId, recordId, release(manual.derivativeId(), "FACE", 0)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_STATE_CONFLICT);
    }

    @Test
    void GPU가_상자별_결과를_돌려주면_작성자가_결과를_보고_다음_취소에도_풀린_상자가_이어진다() {
        autoRedactedBase();
        withdrawPublication();
        long taskId = service.release(author, reportId, recordId, release(baseDerivativeId, "FACE", 0)).derivativeId();

        DeidentificationDtos.ClaimResponse claim = claimOwn(taskId);
        assertThat(claim.release()).singleElement().satisfies(box -> {
            assertThat(box.kind()).isEqualTo("FACE");
            assertThat(box.box()).containsExactly(10, 10, 30, 20);
            assertThat(box.carried()).isFalse();
        });
        long upload = deidTasks.issueUpload(taskId,
                new DeidentificationDtos.UploadRequest(claim.leaseToken(), "image/jpeg", 2048)).uploadFileId();
        deidTasks.complete(taskId, new DeidentificationDtos.CompleteRequest(claim.leaseToken(), upload, false, "deid-v1",
                List.of(new DeidentificationDtos.Detection(List.of(50, 10, 30, 20), 0.95, "both", false, "none")),
                List.of(new DeidentificationDtos.Detection(List.of(90, 40, 20, 10), 0.5, "egoblur", true, "recheck")),
                List.of(),
                List.of(new DeidentificationDtos.ReleaseResult("FACE", List.of(10, 10, 30, 20), true, null))));

        ReportPhotoReviewResponse done = service.review(author, reportId, recordId);
        assertThat(done.derivativeStatus()).isEqualTo(FileDerivativeStatus.READY);
        assertThat(done.release().pending()).isFalse();
        assertThat(done.release().results()).singleElement().satisfies(result -> assertThat(result.released()).isTrue());
        assertThat(done.detectedBoxes()).hasSize(2);

        long next = service.release(author, reportId, recordId, release(taskId, "PLATE", 0)).derivativeId();
        DeidentificationDtos.ClaimResponse second = claimOwn(next);
        assertThat(second.release()).hasSize(2);
        assertThat(second.release().get(0).carried()).isTrue();
        assertThat(second.release().get(1).kind()).isEqualTo("PLATE");
    }

    @Test
    void 가리기_취소_작업이_끝내_실패하면_일반_가리기를_다시_만들고_실패를_알린다() {
        autoRedactedBase();
        withdrawPublication();
        long taskId = service.release(author, reportId, recordId, release(baseDerivativeId, "FACE", 0)).derivativeId();
        DeidentificationDtos.ClaimResponse claim = claimOwn(taskId);

        deidTasks.fail(taskId, new DeidentificationDtos.FailRequest(claim.leaseToken(), "MODEL_ERROR", false));

        ReportPhotoReviewResponse review = service.review(author, reportId, recordId);
        assertThat(review.derivativeVersion()).isEqualTo(3);
        assertThat(review.derivativeStatus()).isEqualTo(FileDerivativeStatus.PENDING);
        assertThat(review.release().failed()).isTrue();
        DeidentificationDtos.ClaimResponse retry = claimOwn(review.derivativeId());
        assertThat(retry.release()).isNull();
    }

    @Test
    void 리포트_생성_전에도_가린_곳을_확인하고_고른_상자만_풀어_달라고_할_수_있다() {
        autoRedactedBase();
        jdbc.update("DELETE FROM report_publication WHERE report_id = ?", reportId);
        jdbc.update("DELETE FROM report WHERE id = ?", reportId);
        FieldSession session = mock(FieldSession.class);
        when(session.getId()).thenReturn(sessionId);
        when(fieldVisitAccess.requirePhotoPreapprovalParticipation(eq(studyId), anyLong(), anyBoolean()))
                .thenReturn(new FieldVisitParticipation(session, null));

        ReportPhotoReviewResponse review = preapproval.review(author, studyId, recordId);
        assertThat(review.detectedBoxes()).hasSize(3);
        assertThatThrownBy(() -> preapproval.review(other, studyId, recordId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REPORT_PUBLICATION_FORBIDDEN);

        ReportPhotoRedactionResponse response = preapproval.release(author, studyId, recordId,
                release(baseDerivativeId, "PLATE", 0));

        assertThat(response.derivativeStatus()).isEqualTo(FileDerivativeStatus.PENDING);
        assertThat(jdbc.queryForObject("SELECT detections::text FROM file_derivative WHERE id = ?",
                String.class, response.derivativeId())).contains("\"kind\": \"PLATE\"").contains("[90, 40, 20, 10]");
        assertThat(preapproval.review(author, studyId, recordId).release().pending()).isTrue();
    }

    private void autoRedactedBase() {
        jdbc.update("""
                UPDATE file_derivative SET pipeline_version = 'deid-v1', detections = ?::jsonb WHERE id = ?
                """, """
                {"faces":[{"box":[10,10,30,20],"score":0.6,"detector":"yunet","releasable":true,"releaseCheck":"none"},
                          {"box":[50,10,30,20],"score":0.95,"detector":"both","releasable":false,"releaseCheck":"none"}],
                 "plates":[{"box":[90,40,20,10],"score":0.5,"detector":"egoblur","releasable":true,"releaseCheck":"recheck"}],
                 "reviewReasons":[]}
                """, baseDerivativeId);
    }

    private void withdrawPublication() {
        jdbc.update("UPDATE report_publication SET status = 'WITHDRAWN', withdrawn_at = now(), withdrawn_by = published_by, withdraw_reason = 'LEADER' WHERE report_id = ?",
                reportId);
    }

    /** 다른 시험이 남긴 대기 작업을 치우고 이 작업을 맡는다. */
    private DeidentificationDtos.ClaimResponse claimOwn(long taskId) {
        jdbc.update("UPDATE file_derivative SET status = 'FAILED' WHERE status = 'PENDING' AND id <> ?", taskId);
        DeidentificationDtos.ClaimResponse claim = deidTasks.claim("test-worker").orElseThrow();
        assertThat(claim.taskId()).isEqualTo(taskId);
        return claim;
    }

    private static ReportPhotoReleaseRequest release(long base, String kind, int index) {
        return new ReportPhotoReleaseRequest(base, List.of(new ReportPhotoReleaseRequest.BoxRef(kind, index)));
    }

    private static ReportPhotoRedactionRequest boxes(long base) {
        return new ReportPhotoRedactionRequest(base, List.of(new ReportPhotoRedactionRequest.Box(10, 10, 30, 20)));
    }

    private void seed() {
        String key = UUID.randomUUID().toString().substring(0, 8);
        author = member("fe004-a-" + key);
        other = member("fe004-o-" + key);
        long apartmentId = jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, 'FE004', 127.0, 37.5) RETURNING id
                """, Long.class, "FE004-" + key);
        studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'FE004', 3, ?, 'IN_PROGRESS') RETURNING id
                """, Long.class, apartmentId, author, "fe004-" + key);
        sessionId = jdbc.queryForObject("""
                INSERT INTO field_session (study_id, status) VALUES (?, 'IN_PROGRESS') RETURNING id
                """, Long.class, studyId);
        long checklistId = jdbc.queryForObject("""
                INSERT INTO checklist (session_id, member_id) VALUES (?, ?) RETURNING id
                """, Long.class, sessionId, author);
        long itemId = jdbc.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order)
                VALUES (?, 'NOISE', '소음', 1) RETURNING id
                """, Long.class, checklistId);
        sourceFileId = file("field-photo/fe004/" + key + "/source.jpg");
        recordId = jdbc.queryForObject("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type,
                    photo_file_id, client_request_id, request_fingerprint)
                VALUES (?, ?, ?, 'PHOTO', ?, ?, 'fp') RETURNING id
                """, Long.class, sessionId, itemId, author, sourceFileId, "fe004-photo-" + key);
        long copyFileId = file("field-photo/fe004/" + key + "/copy.jpg");
        baseDerivativeId = jdbc.queryForObject("""
                INSERT INTO file_derivative (source_file_id, derivative_file_id, derivative_kind, version,
                    status, source_etag, processor)
                VALUES (?, ?, 'PUBLIC_REDACTED', 1, 'READY', '"source-etag"', 'ai-002/gpu') RETURNING id
                """, Long.class, sourceFileId, copyFileId);
        reportId = jdbc.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage,
                                    result_json, completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', '{}'::jsonb, now()) RETURNING id
                """, Long.class, studyId, apartmentId, sessionId);
        jdbc.update("INSERT INTO report_publication_photo_approval (field_record_id, derivative_id) VALUES (?, ?)",
                recordId, baseDerivativeId);
        jdbc.update("""
                INSERT INTO report_publication (report_id, version, content_json, published_by)
                VALUES (?, 1, ?::jsonb, ?)
                """, reportId, "{\"photos\":[{\"derivativeId\":" + baseDerivativeId + ",\"category\":\"NOISE\"}]}",
                author);
    }

    private long member(String name) {
        return jdbc.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed)
                VALUES (?, ?, false, true, false) RETURNING id
                """, Long.class, name + "@test.local", name);
    }

    private long file(String s3Key) {
        return jdbc.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, s3_key, content_type,
                    size_bytes, upload_status, content_etag)
                VALUES (?, ?, 'FIELD_PHOTO', ?, 'image/jpeg', 4096, 'COMPLETED', '"source-etag"') RETURNING id
                """, Long.class, author, studyId, s3Key);
    }

    private static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.LIGHT_GRAY);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
