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
                privacyRedactor.redact(request.generationResult());
        if (redaction.redacted()) {
            log.info(
                    "리포트 공개 텍스트의 개인정보를 가렸습니다. reportId={}, findingCounts={}",
                    reportId,
                    redaction.findingCounts()
            );
        }
        JsonNode generationResult = objectMapper.valueToTree(
                redaction.generationResult()
        );

        evidenceWriteRepository.insertAll(reportId, evidenceRows);
        report.complete(generationResult, payloadHash, now);
        int sufficient = (int) request.generationResult().categories().stream()
                .filter(category -> Boolean.TRUE.equals(category.dataSufficient())).count();
        executionRecorder.reportCompleted(reportId, request.processingAttempt(),
                sufficient, request.generationResult().categories().size() - sufficient);
        eventPublisher.publishEvent(new ReportCompletedEvent(
                reportId,
                report.getStudyId()
        ));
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
