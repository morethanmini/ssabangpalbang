package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.fieldvisit.service.GeneratedChecklistContent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Best-effort boundary between business flows and history writes. A failed record never changes
 * the business result: checklist records use their own transaction, and report records roll back
 * only to their savepoint inside the report transaction (see {@link AiExecutionSavepoint}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiExecutionRecorder {

    private final AiExecutionWriter writer;
    private final AiExecutionSavepoint savepoint;

    public AiExecutionWriter.ChecklistStart beginChecklist(Long studyId, Long sessionId,
            Long memberId, String attemptId, boolean clientProvided, boolean existing) {
        try {
            return writer.beginChecklist(studyId, sessionId, memberId, attemptId,
                    clientProvided, existing, UUID.randomUUID().toString());
        } catch (RuntimeException exception) {
            log.warn("AI execution history unavailable. code=CHECKLIST_BEGIN_FAILED type={}",
                    exception.getClass().getSimpleName());
            return null;
        }
    }

    public void finishChecklist(AiExecutionWriter.ChecklistStart start,
            GeneratedChecklistContent content, boolean adopted, boolean concurrentResult,
            long durationMillis) {
        if (start == null) return;
        record("CHECKLIST_FINISH_FAILED", () -> writer.finishChecklist(
                start, content, adopted, concurrentResult, durationMillis));
    }

    public void failChecklist(AiExecutionWriter.ChecklistStart start) {
        if (start == null) return;
        record("CHECKLIST_FAIL_FAILED", () -> writer.failChecklist(start));
    }

    public void reportRequested(Long studyId, Long sessionId) {
        recordInReportTransaction("REPORT_REQUEST_FAILED", () -> writer.ensureReportRun(
                studyId, sessionId));
    }

    public void reportAcquired(Long studyId, Long sessionId, Long reportId,
                               int attemptNo, boolean leaseReclaim) {
        recordInReportTransaction("REPORT_ACQUIRE_FAILED", () -> writer.acquireReport(
                studyId, sessionId, reportId, attemptNo, leaseReclaim));
    }

    public void reportProgress(Long reportId, int attemptNo, String stage) {
        recordInReportTransaction("REPORT_PROGRESS_FAILED", () -> writer.reportProgress(
                reportId, attemptNo, stage));
    }

    public void reportCompleted(Long reportId, int attemptNo,
                                int sufficient, int insufficient) {
        reportCompleted(reportId, attemptNo, sufficient, insufficient, null);
    }

    /** {@code generationMode}: the worker's {@code generation.mode} (LLM/STATIC), or null. */
    public void reportCompleted(Long reportId, int attemptNo,
                                int sufficient, int insufficient, String generationMode) {
        recordInReportTransaction("REPORT_COMPLETE_FAILED", () -> writer.completeReport(
                reportId, attemptNo, sufficient, insufficient, generationMode));
    }

    public void reportFailed(Long reportId, int attemptNo, String stage,
                             String errorCode, boolean retryable) {
        recordInReportTransaction("REPORT_FAIL_FAILED", () -> writer.failReport(
                reportId, attemptNo, stage, errorCode, retryable));
    }

    private void recordInReportTransaction(String code, Runnable action) {
        record(code, () -> savepoint.run(action));
    }

    private void record(String code, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            // Never log SQL parameters, request bodies or exception messages.
            log.warn("AI execution history unavailable. code={} type={}", code,
                    exception.getClass().getSimpleName());
        }
    }
}
