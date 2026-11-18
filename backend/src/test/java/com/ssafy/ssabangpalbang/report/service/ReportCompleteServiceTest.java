package com.ssafy.ssabangpalbang.report.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionRecorder;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldSessionStatus;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.privacy.PublicTextResidualRiskDetector;
import com.ssafy.ssabangpalbang.report.domain.Report;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import com.ssafy.ssabangpalbang.report.dto.request.ReportCompleteRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportEvidenceResultRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest;
import com.ssafy.ssabangpalbang.report.integration.ReportCompletedEvent;
import com.ssafy.ssabangpalbang.report.repository.ReportEvidenceWriteRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportInputQueryRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportCompleteServiceTest {

    private static final long REPORT_ID = 48L;
    private static final String HELD = "[개인정보 확인 필요로 비공개]";
    private static final Instant NOW = Instant.parse("2026-08-02T03:30:00Z");
    private static final OffsetDateTime SNAPSHOT_AT = OffsetDateTime.ofInstant(
            NOW,
            ZoneOffset.UTC
    );

    @Mock
    private ReportRepository reportRepository;
    @Mock
    private ReportInputQueryRepository reportInputQueryRepository;
    @Mock
    private ReportEvidenceWriteRepository evidenceWriteRepository;
    @Mock
    private ReportCompleteValidator validator;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules();
    private final ReportProcessingTokenIssuer tokenIssuer =
            new ReportProcessingTokenIssuer();
    private ReportCompletionPayloadHasher payloadHasher;
    private final AiExecutionRecorder executionRecorder = mock(AiExecutionRecorder.class);
    private ReportCompleteService service;
    private Report report;
    private ReportProcessingToken token;

    @BeforeEach
    void setUp() {
        payloadHasher = new ReportCompletionPayloadHasher(objectMapper);
        service = serviceWith(new ReportResultPrivacyRedactor(
                new PublicTextPrivacyInspector(),
                new PublicTextResidualRiskDetector()
        ));
        token = tokenIssuer.issue();
        report = Report.create(7L, 3L, 100L);
        ReflectionTestUtils.setField(report, "id", REPORT_ID);
        report.acquire(token.sha256Hash(), NOW.plusSeconds(120));
        when(reportRepository.findByIdForUpdate(REPORT_ID))
                .thenReturn(Optional.of(report));
    }

    @Test
    void 유효한_완료_요청은_결과와_근거를_한번만_저장하고_DONE으로_전환한다() {
        ReportCompleteRequest request = request("완료 결과", 1, token.rawValue());
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        List<ReportEvidenceWriteRepository.EvidenceRow> evidenceRows = List.of(
                new ReportEvidenceWriteRepository.EvidenceRow(
                        101L,
                        "feature.transport",
                        1
                )
        );
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(evidenceRows);

        service.complete(REPORT_ID, request);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getProgressStage()).isEqualTo("COMPLETED");
        assertThat(report.getResultJson()).isEqualTo(
                objectMapper.valueToTree(request.generationResult())
        );
        assertThat(report.getCompletePayloadHash())
                .isEqualTo(payloadHasher.hash(request));
        assertThat(report.getCompletedAt()).isEqualTo(NOW);
        assertThat(report.getProcessingLeaseExpiresAt()).isNull();
        assertThat(report.getProcessingAttempt()).isEqualTo(1);
        assertThat(report.getProcessingTokenHash())
                .isEqualTo(token.sha256Hash());
        verify(evidenceWriteRepository).insertAll(REPORT_ID, evidenceRows);
        verify(eventPublisher).publishEvent(
                new ReportCompletedEvent(REPORT_ID, 7L, false)
        );
    }

    @Test
    void 공개_텍스트의_연락처와_호수를_가려_저장하고_원본_payload로_멱등_처리한다() {
        ReportCompleteRequest request = request(
                "101동 1203호 참여자가 010-1234-5678로 관리사무소 문의를 남겼습니다.",
                1,
                token.rawValue()
        );
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(List.of());

        service.complete(REPORT_ID, request);
        service.complete(REPORT_ID, request);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getResultJson().path("summary").asText()).isEqualTo(
                "[호수 비공개] 참여자가 [연락처 비공개]로 관리사무소 문의를 남겼습니다."
        );
        assertThat(report.getResultJson().toString())
                .doesNotContain("1203")
                .doesNotContain("5678");
        assertThat(report.getCompletePayloadHash())
                .isEqualTo(payloadHasher.hash(request));
        verify(validator).validate(request, snapshot);
        verify(eventPublisher).publishEvent(
                new ReportCompletedEvent(REPORT_ID, 7L, false)
        );
    }

    @Test
    void 가린_뒤_잔여_위험이_있으면_필드를_보류하고_held_이벤트로_완료한다() {
        ReportCompleteRequest request = request(
                "관리사무소 공지에 B-1203호 세대 누수 안내가 있었습니다.",
                1,
                token.rawValue()
        );
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(List.of());

        service.complete(REPORT_ID, request);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getResultJson().path("title").asText())
                .isEqualTo("테스트 리포트");
        assertThat(report.getResultJson().path("summary").asText())
                .isEqualTo(HELD);
        assertThat(report.getResultJson().toString()).doesNotContain("1203");
        assertThat(report.getCompletePayloadHash())
                .isEqualTo(payloadHasher.hash(request));
        verify(eventPublisher).publishEvent(
                new ReportCompletedEvent(REPORT_ID, 7L, true)
        );
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void 가림_중_예외가_나도_모든_공개_텍스트를_보류하고_DONE으로_완료한다(
            CapturedOutput output
    ) {
        service = serviceWith(new ReportResultPrivacyRedactor(
                new PublicTextPrivacyInspector(),
                new PublicTextResidualRiskDetector()
        ) {
            @Override
            public Result redact(ReportGenerationResultRequest source) {
                throw new IllegalStateException("원문 " + source.summary());
            }
        });
        ReportCompleteRequest request = request(
                "101동 1203호 참여자 010-1234-5678",
                1,
                token.rawValue()
        );
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(List.of());

        service.complete(REPORT_ID, request);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getResultJson().path("title").asText())
                .isEqualTo(HELD);
        assertThat(report.getResultJson().path("summary").asText())
                .isEqualTo(HELD);
        assertThat(report.getResultJson().toString())
                .doesNotContain("1203")
                .doesNotContain("5678")
                .doesNotContain("테스트 리포트");
        assertThat(report.getCompletePayloadHash())
                .isEqualTo(payloadHasher.hash(request));
        verify(eventPublisher).publishEvent(
                new ReportCompletedEvent(REPORT_ID, 7L, true)
        );
        verify(executionRecorder).reportCompleted(REPORT_ID, 1, 0, 0, null);
        assertThat(output.getAll())
                .contains("java.lang.IllegalStateException")
                .doesNotContain("1203")
                .doesNotContain("5678")
                .doesNotContain("원문 ");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void 가림_중_StackOverflowError가_나도_모든_공개_텍스트를_보류하고_DONE으로_완료한다(
            CapturedOutput output
    ) {
        service = serviceWith(new ReportResultPrivacyRedactor(
                new PublicTextPrivacyInspector(),
                new PublicTextResidualRiskDetector()
        ) {
            @Override
            public Result redact(ReportGenerationResultRequest source) {
                throw new StackOverflowError();
            }
        });
        ReportCompleteRequest request = request(
                "101동 1203호 참여자 010-1234-5678",
                1,
                token.rawValue()
        );
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(List.of());

        service.complete(REPORT_ID, request);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getResultJson().path("title").asText())
                .isEqualTo(HELD);
        assertThat(report.getResultJson().path("summary").asText())
                .isEqualTo(HELD);
        assertThat(report.getResultJson().toString())
                .doesNotContain("1203")
                .doesNotContain("5678");
        verify(eventPublisher).publishEvent(
                new ReportCompletedEvent(REPORT_ID, 7L, true)
        );
        assertThat(output.getAll()).contains("java.lang.StackOverflowError");
    }

    @Test
    void 이천자_한글_숫자열_요약도_예외_없이_보류하고_DONE으로_완료한다() {
        ReportCompleteRequest request = request(
                "일".repeat(2000),
                1,
                token.rawValue()
        );
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(List.of());

        service.complete(REPORT_ID, request);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getResultJson().path("title").asText())
                .isEqualTo("테스트 리포트");
        assertThat(report.getResultJson().path("summary").asText())
                .isEqualTo(HELD);
        verify(eventPublisher).publishEvent(
                new ReportCompletedEvent(REPORT_ID, 7L, true)
        );
    }

    @Test
    void 근거_저장에_실패하면_Report_완료_상태를_변경하지_않는다() {
        ReportCompleteRequest request = request("완료 결과", 1, token.rawValue());
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        List<ReportEvidenceWriteRepository.EvidenceRow> evidenceRows = List.of(
                new ReportEvidenceWriteRepository.EvidenceRow(
                        101L,
                        "feature.transport",
                        1
                )
        );
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(evidenceRows);
        doThrow(new IllegalStateException("insert failed"))
                .when(evidenceWriteRepository)
                .insertAll(REPORT_ID, evidenceRows);

        assertThatThrownBy(() -> service.complete(REPORT_ID, request))
                .isInstanceOf(IllegalStateException.class);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.IN_PROGRESS);
        assertThat(report.getResultJson()).isNull();
        assertThat(report.getCompletePayloadHash()).isNull();
        assertThat(report.getCompletedAt()).isNull();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void 완료된_Report에_동일한_Token_attempt_payload를_재전송하면_멱등_성공한다() {
        ReportCompleteRequest request = request("완료 결과", 1, token.rawValue());
        completeReport(request);

        service.complete(REPORT_ID, request);

        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        verifyNoInteractions(
                reportInputQueryRepository,
                evidenceWriteRepository,
                validator
        );
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void 완료된_Report에_변경된_payload를_재전송하면_충돌이다() {
        ReportCompleteRequest original = request(
                "최초 완료 결과",
                1,
                token.rawValue()
        );
        completeReport(original);

        assertError(
                request("변경된 완료 결과", 1, token.rawValue()),
                ErrorCode.COMPLETE_PAYLOAD_CONFLICT
        );
        verifyNoInteractions(
                reportInputQueryRepository,
                evidenceWriteRepository,
                validator
        );
    }

    @Test
    void processingAttempt가_다르면_만료된_처리권이다() {
        assertError(
                request("완료 결과", 2, token.rawValue()),
                ErrorCode.STALE_PROCESSING_TOKEN
        );
        verify(evidenceWriteRepository, never()).countByReportId(REPORT_ID);
    }

    @Test
    void processingToken이_다르면_만료된_처리권이다() {
        assertError(
                request("완료 결과", 1, "different-token"),
                ErrorCode.STALE_PROCESSING_TOKEN
        );
        verify(evidenceWriteRepository, never()).countByReportId(REPORT_ID);
    }

    @Test
    void Lease가_현재_시각과_같으면_만료된_처리권이다() {
        ReflectionTestUtils.setField(
                report,
                "processingLeaseExpiresAt",
                NOW
        );

        assertError(
                request("완료 결과", 1, token.rawValue()),
                ErrorCode.STALE_PROCESSING_TOKEN
        );
        verify(evidenceWriteRepository, never()).countByReportId(REPORT_ID);
    }

    @Test
    void 완료는_현재_처리권_시도와_범주_충분_여부_개수로_기록한다() {
        ReportCompleteRequest request = request("완료 결과", 1, token.rawValue());
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(List.of());

        service.complete(REPORT_ID, request);

        verify(executionRecorder).reportCompleted(REPORT_ID, 1, 0, 0, null);
    }

    @Test
    void 완료_기록에_Worker의_생성_방식을_넘긴다() {
        ReportCompleteRequest base = request("완료 결과", 1, token.rawValue());
        ReportCompleteRequest request = new ReportCompleteRequest(
                base.processingToken(),
                base.processingAttempt(),
                base.generationResult(),
                base.evidenceResult(),
                new ReportCompleteRequest.Generation("STATIC", null, null, null, null)
        );
        ReportInputQueryRepository.Snapshot snapshot = validSnapshot();
        when(evidenceWriteRepository.countByReportId(REPORT_ID)).thenReturn(0L);
        when(reportInputQueryRepository.loadSnapshot(REPORT_ID))
                .thenReturn(Optional.of(snapshot));
        when(validator.validate(request, snapshot)).thenReturn(List.of());

        service.complete(REPORT_ID, request);

        verify(executionRecorder).reportCompleted(REPORT_ID, 1, 0, 0, "STATIC");
    }

    @Test
    void 멱등_재전송과_만료된_처리권은_기록하지_않는다() {
        assertError(
                request("완료 결과", 2, token.rawValue()),
                ErrorCode.STALE_PROCESSING_TOKEN
        );
        ReportCompleteRequest request = request("완료 결과", 1, token.rawValue());
        completeReport(request);

        service.complete(REPORT_ID, request);

        verifyNoInteractions(executionRecorder);
    }

    private ReportCompleteService serviceWith(
            ReportResultPrivacyRedactor privacyRedactor
    ) {
        return new ReportCompleteService(
                reportRepository,
                reportInputQueryRepository,
                evidenceWriteRepository,
                tokenIssuer,
                payloadHasher,
                validator,
                privacyRedactor,
                objectMapper,
                Clock.fixed(NOW, ZoneOffset.UTC),
                eventPublisher,
                executionRecorder
        );
    }

    private void completeReport(ReportCompleteRequest request) {
        report.complete(
                objectMapper.valueToTree(request.generationResult()),
                null,
                payloadHasher.hash(request),
                NOW.minusSeconds(1)
        );
    }

    private void assertError(
            ReportCompleteRequest request,
            ErrorCode expected
    ) {
        assertThatThrownBy(() -> service.complete(REPORT_ID, request))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(expected)
                );
    }

    private ReportCompleteRequest request(
            String summary,
            int attempt,
            String rawToken
    ) {
        return new ReportCompleteRequest(
                rawToken,
                attempt,
                new ReportGenerationResultRequest(
                        "테스트 리포트",
                        summary,
                        new ReportGenerationResultRequest.Metrics(
                                0,
                                0,
                                0.0,
                                0
                        ),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of()
                ),
                new ReportEvidenceResultRequest(List.of())
        );
    }

    private ReportInputQueryRepository.Snapshot validSnapshot() {
        return new ReportInputQueryRepository.Snapshot(
                new ReportInputQueryRepository.ContextRow(
                        REPORT_ID,
                        7L,
                        100L,
                        3L,
                        FieldSessionStatus.ENDED,
                        SNAPSHOT_AT.minusHours(1),
                        SNAPSHOT_AT.minusMinutes(1),
                        SNAPSHOT_AT,
                        true
                ),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
    }
}
