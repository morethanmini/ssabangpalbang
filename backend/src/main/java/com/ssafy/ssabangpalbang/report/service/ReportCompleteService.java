package com.ssafy.ssabangpalbang.report.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionRecorder;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.report.domain.Report;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import com.ssafy.ssabangpalbang.report.dto.request.ReportCompleteRequest;
import com.ssafy.ssabangpalbang.report.integration.ReportCompletedEvent;
import com.ssafy.ssabangpalbang.report.repository.ReportEvidenceWriteRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportInputQueryRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReportCompleteService {

    private final ReportRepository reportRepository;
    private final ReportInputQueryRepository reportInputQueryRepository;
    private final ReportEvidenceWriteRepository evidenceWriteRepository;
    private final ReportProcessingTokenIssuer tokenIssuer;
    private final ReportCompletionPayloadHasher payloadHasher;
    private final ReportCompleteValidator validator;
    private final ReportResultPrivacyRedactor privacyRedactor;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;
    private final AiExecutionRecorder executionRecorder;

    @Transactional
    public void complete(Long reportId, ReportCompleteRequest request) {
        String payloadHash = payloadHasher.hash(request);
        Report report = reportRepository.findByIdForUpdate(reportId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.REPORT_NOT_FOUND
                ));

        if (report.getStatus() == ReportStatus.DONE) {
            completeIdempotently(report, request, payloadHash);
            return;
        }

        Instant now = clock.instant();
        requireActiveProcessingRight(report, request, now);
        if (report.getResultJson() != null
                || report.getCompletePayloadHash() != null
                || evidenceWriteRepository.countByReportId(reportId) > 0) {
            throw new BusinessException(
                    ErrorCode.COMPLETE_PAYLOAD_CONFLICT
            );
        }

        ReportInputQueryRepository.Snapshot snapshot =
                reportInputQueryRepository.loadSnapshot(reportId)
                        .filter(value -> value.context().sourceValid())
                        .orElseThrow(() -> new BusinessException(
                                ErrorCode.REPORT_NOT_FOUND
                        ));
        List<ReportEvidenceWriteRepository.EvidenceRow> evidenceRows =
                validator.validate(request, snapshot);
        // payloadHash는 원본 요청 기준이다. 가림은 결정적이라 재시도도 같은 결과를 저장한다.
        ReportResultPrivacyRedactor.Result redaction =
                redactPublicText(reportId, request);
        JsonNode generationResult = objectMapper.valueToTree(
                redaction.generationResult()
        );

        evidenceWriteRepository.insertAll(reportId, evidenceRows);
        JsonNode generation = request.generation() == null
                ? null
                : objectMapper.valueToTree(request.generation());
        report.complete(generationResult, generation, payloadHash, now);
        int sufficient = (int) request.generationResult().categories().stream()
                .filter(category -> Boolean.TRUE.equals(category.dataSufficient())).count();
        executionRecorder.reportCompleted(reportId, request.processingAttempt(),
                sufficient, request.generationResult().categories().size() - sufficient,
                request.generation() == null ? null : request.generation().mode());
        eventPublisher.publishEvent(new ReportCompletedEvent(
                reportId,
                report.getStudyId(),
                redaction.held()
        ));
    }

    /**
     * BE-010 공개 텍스트를 가린다. 가림 중 예외(StackOverflowError 포함)가 나도
     * 리포트 완료는 계속하되 모든 공개 텍스트를 보류 문구로 바꾼다(원문 fallback 없음).
     * 로그에는 원문·예외 메시지 대신 예외 클래스명과 건수만 남긴다.
     */
    private ReportResultPrivacyRedactor.Result redactPublicText(
            Long reportId,
            ReportCompleteRequest request
    ) {
        ReportResultPrivacyRedactor.Result redaction;
        try {
            redaction = privacyRedactor.redact(request.generationResult());
        } catch (RuntimeException | StackOverflowError exception) {
            // 정규식 재귀가 깊어지는 입력에서도 원문을 공개하지 않고 보류 경로를 탄다.
            redaction = ReportResultPrivacyRedactor.holdAll(
                    request.generationResult()
            );
            log.warn(
                    "리포트 공개 텍스트 가림에 실패해 모든 공개 텍스트를 보류합니다. "
                            + "reportId={}, exceptionType={}, heldFieldCount={}",
                    reportId,
                    exception.getClass().getName(),
                    redaction.heldFieldCount()
            );
            return redaction;
        }
        if (redaction.redacted() || redaction.held()) {
            log.info(
                    "리포트 공개 텍스트의 개인정보를 가렸습니다. "
                            + "reportId={}, findingCounts={}, heldFieldCount={}",
                    reportId,
                    redaction.findingCounts(),
                    redaction.heldFieldCount()
            );
        }
        return redaction;
    }

    private void completeIdempotently(
            Report report,
            ReportCompleteRequest request,
            String payloadHash
    ) {
        if (report.getProcessingAttempt() == request.processingAttempt()
                && tokenIssuer.matches(
                request.processingToken(),
                report.getProcessingTokenHash()
        )
                && payloadHasher.matches(
                payloadHash,
                report.getCompletePayloadHash()
        )) {
            return;
        }
        throw new BusinessException(ErrorCode.COMPLETE_PAYLOAD_CONFLICT);
    }

    private void requireActiveProcessingRight(
            Report report,
            ReportCompleteRequest request,
            Instant now
    ) {
        if (report.getStatus() != ReportStatus.IN_PROGRESS
                || !report.hasActiveLease(now)
                || report.getProcessingAttempt()
                != request.processingAttempt()
                || !tokenIssuer.matches(
                request.processingToken(),
                report.getProcessingTokenHash()
        )) {
            throw new BusinessException(ErrorCode.STALE_PROCESSING_TOKEN);
        }
    }
}
