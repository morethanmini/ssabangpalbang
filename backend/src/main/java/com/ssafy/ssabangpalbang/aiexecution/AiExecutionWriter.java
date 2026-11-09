package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.fieldvisit.service.GeneratedChecklistContent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes only bounded codes and measurements; never stores AI input or output.
 *
 * <p>Checklist records run in their own short transaction because checklist generation has no
 * business transaction. Report records have no transaction of their own: they run in the
 * caller's report transaction behind a savepoint ({@link AiExecutionSavepoint}), so they commit
 * together with the report state change and a failing record rolls back only to its savepoint.
 *
 * <p>Correctness never depends on call order: run rows are locked, run results are changed only
 * by the attempt that currently owns the run (compare-and-set on attempt_count), and every event
 * has a unique dedup key.
 */
@Service
@RequiredArgsConstructor
public class AiExecutionWriter {

    private final JdbcClient jdbc;
    private final AiExecutionProperties properties;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ChecklistStart beginChecklist(Long studyId, Long sessionId, Long memberId,
                                         String attemptId, boolean clientProvided, boolean existing,
                                         String deliveryId) {
        String key = "CHECKLIST:" + sessionId + ":" + memberId + ":" + attemptId;
        jdbc.sql("""
                INSERT INTO ai_execution_run (run_key, feature_type, trigger_type, study_id,
                    field_session_id, member_id, client_attempt_id, client_attempt_id_provided, status)
                VALUES (:key, 'CHECKLIST', 'USER_REQUEST', :study, :session, :member,
                    :attempt, :provided, 'PENDING') ON CONFLICT (run_key) DO NOTHING
                """).param("key", key).param("study", studyId).param("session", sessionId)
                .param("member", memberId).param("attempt", attemptId)
                .param("provided", clientProvided).update();
        RunRow run = jdbc.sql("""
                SELECT id, status, attempt_count, started_at FROM ai_execution_run
                WHERE run_key = :key FOR UPDATE
                """).param("key", key).query((rs, row) -> new RunRow(
                rs.getLong("id"), rs.getString("status"), rs.getInt("attempt_count"),
                rs.getTimestamp("started_at") == null ? null :
                        rs.getTimestamp("started_at").toInstant())).single();
        // A delivery without an attempt still generates and may save the checklist the user
        // gets, so its result counts as adopted unless it loses the save (concurrent result).
        ChecklistStart delivery = new ChecklistStart(run.id(), 0, true, deliveryId);
        if (existing) {
            // Only a run created by this request is classified as reuse. A run that generated
            // or is still generating keeps its own result; this delivery is an event only.
            jdbc.sql("""
                    UPDATE ai_execution_run SET status='SUCCEEDED', reuse_type='EXISTING_RESULT',
                        result_adopted=false, finished_at=now(), updated_at=now()
                    WHERE id=:id AND status='PENDING'
                    """).param("id", run.id()).update();
            insertEvents(List.of(new EventRow(run.id(), null, "REUSED_EXISTING_RESULT", null,
                    null, null, null, null, key(delivery, "reuse", null))));
            return delivery;
        }
        if ("IN_PROGRESS".equals(run.status()) && run.startedAt() != null
                && run.startedAt().isAfter(Instant.now().minus(
                properties.checklistStaleAfter()))) {
            insertEvents(List.of(new EventRow(run.id(), null, "DUPLICATE_IN_FLIGHT", null,
                    null, null, null, null, key(delivery, "duplicate", null))));
            return delivery;
        }
        if ("SUCCEEDED".equals(run.status())) {
            // The run already has a result but the checklist is gone, so the service generates
            // again. The run keeps its result and this delivery is recorded as events.
            insertEvents(List.of(new EventRow(run.id(), null, "REGENERATED_AFTER_SUCCESS", null,
                    null, null, null, null, key(delivery, "regenerate", null))));
            return delivery;
        }
        int next = run.attemptCount() + 1;
        if ("IN_PROGRESS".equals(run.status()) && run.attemptCount() > 0) {
            jdbc.sql("""
                    UPDATE ai_execution_attempt SET status='FAILED', finished_at=now(),
                        error_code='STALE_RETRY' WHERE run_id=:id AND attempt_no=:attempt
                        AND status='IN_PROGRESS'
                    """).param("id", run.id()).param("attempt", run.attemptCount()).update();
        }
        String kind = next == 1 ? "FIRST" : "RETRY";
        jdbc.sql("""
                UPDATE ai_execution_run SET status='IN_PROGRESS', attempt_count=:count,
                    started_at=now(), finished_at=NULL, updated_at=now() WHERE id=:id
                """).param("count", next).param("id", run.id()).update();
        jdbc.sql("""
                INSERT INTO ai_execution_attempt (run_id, attempt_no, attempt_kind, status)
                VALUES (:id, :attempt, :kind, 'IN_PROGRESS')
                """).param("id", run.id()).param("attempt", next).param("kind", kind).update();
        ChecklistStart start = new ChecklistStart(run.id(), next, true, deliveryId);
        insertEvents(List.of(new EventRow(run.id(), next, "ATTEMPT_STARTED", null, null, null,
                null, null, key(start, "start", null))));
        return start;
    }

    /**
     * Attempt update, run compare-and-set and all result events in one transaction, so the run
     * state and its events are recorded together or not at all.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finishChecklist(ChecklistStart start, GeneratedChecklistContent content,
                                boolean adopted, boolean concurrentResult, long durationMillis) {
        if (start == null) return;
        String first = content.fallbackTrail().isEmpty() ? null
                : content.fallbackTrail().get(0).reason().name();
        String last = content.fallbackReason() == null ? null : content.fallbackReason().name();
        String tier = content.fallback() ? content.fallbackTier() : "NONE";
        String resultType = concurrentResult ? "CONCURRENT_RESULT" : "CHECKLIST_RESULT";
        if (start.attemptNo() > 0) {
            lockRun(start.runId());
            jdbc.sql("""
                    UPDATE ai_execution_attempt SET status='SUCCEEDED', finished_at=now()
                    WHERE run_id=:id AND attempt_no=:attempt AND status='IN_PROGRESS'
                    """).param("id", start.runId()).param("attempt", start.attemptNo()).update();
            int owned = jdbc.sql("""
                    UPDATE ai_execution_run SET status='SUCCEEDED', ai_called=:called,
                        result_adopted=:adopted, reuse_type=:reuse, fallback_tier=:tier,
                        first_reason_code=:first, final_reason_code=:last,
                        finished_at=now(), updated_at=now()
                    WHERE id=:id AND attempt_count=:attempt AND status='IN_PROGRESS'
                    """).param("called", content.aiCalled()).param("adopted", adopted)
                    .param("reuse", concurrentResult ? "CONCURRENT_RESULT" : null)
                    .param("tier", tier).param("first", first).param("last", last)
                    .param("id", start.runId()).param("attempt", start.attemptNo()).update();
            if (owned == 0) {
                // A newer attempt owns the run; keep its state and record this late result only.
                resultType = "STALE_ATTEMPT_RESULT";
            }
        }
        Integer attempt = start.attemptNo() == 0 ? null : start.attemptNo();
        List<EventRow> events = new ArrayList<>();
        events.add(new EventRow(start.runId(), attempt, resultType, null, last, tier,
                content.aiCalled(), null, key(start, "result", null)));
        for (int i = 0; i < content.fallbackTrail().size(); i++) {
            GeneratedChecklistContent.FallbackStep step = content.fallbackTrail().get(i);
            events.add(new EventRow(start.runId(), attempt, "FALLBACK_STEP", step.stage(),
                    step.reason().name(), tier, content.aiCalled(), null,
                    key(start, "fallback", String.valueOf(i))));
        }
        events.add(new EventRow(start.runId(), attempt, "DURATION", null, null, null, null,
                new Duration(Math.max(0, durationMillis), adopted), key(start, "duration", null)));
        insertEvents(events);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failChecklist(ChecklistStart start) {
        if (start == null) return;
        String type = "FAILED";
        if (start.attemptNo() > 0) {
            lockRun(start.runId());
            jdbc.sql("""
                    UPDATE ai_execution_attempt SET status='FAILED', finished_at=now(),
                        error_code='GENERATE_FAILED'
                    WHERE run_id=:id AND attempt_no=:attempt AND status='IN_PROGRESS'
                    """).param("id", start.runId()).param("attempt", start.attemptNo()).update();
            int owned = jdbc.sql("""
                    UPDATE ai_execution_run SET status='FAILED', finished_at=now(), updated_at=now()
                    WHERE id=:id AND attempt_count=:attempt AND status='IN_PROGRESS'
                    """).param("id", start.runId()).param("attempt", start.attemptNo()).update();
            if (owned == 0) type = "STALE_ATTEMPT_FAILED";
        }
        insertEvents(List.of(new EventRow(start.runId(),
                start.attemptNo() == 0 ? null : start.attemptNo(), type, null,
                "GENERATE_FAILED", null, null, null, key(start, "failed", null))));
    }

    /** Run row first, then attempt rows: the same order as beginChecklist, so no deadlock. */
    private void lockRun(long runId) {
        jdbc.sql("SELECT id FROM ai_execution_run WHERE id=:id FOR UPDATE")
                .param("id", runId).query(Long.class).optional();
    }

    /** Called in the request transaction after its changes are flushed. */
    public void ensureReportRun(Long studyId, Long sessionId) {
        ReportRequest request = jdbc.sql("""
                SELECT id, retry_requested_at IS NOT NULL AS retry
                FROM report WHERE study_id=:study AND field_session_id=:session
                """).param("study", studyId).param("session", sessionId)
                .query((rs, row) -> new ReportRequest(rs.getLong(1), rs.getBoolean(2)))
                .optional().orElse(null);
        if (request == null) return;
        openReportRun(studyId, sessionId, request.reportId(),
                request.retry() ? "USER_RETRY" : "USER_REQUEST");
    }

    public void acquireReport(Long studyId, Long sessionId, Long reportId,
                              int processingAttempt, boolean leaseReclaim) {
        // The request record normally opened the run in the request transaction. If that record
        // failed, the run is opened here with an UNKNOWN trigger instead of guessing one.
        long runId = openReportRun(studyId, sessionId, reportId, "UNKNOWN");
        int attemptNo = jdbc.sql("""
                SELECT COALESCE(MAX(attempt_no), 0) + 1 FROM ai_execution_attempt WHERE run_id=:id
                """).param("id", runId).query(Integer.class).single();
        if (leaseReclaim && attemptNo > 1) {
            jdbc.sql("""
                    UPDATE ai_execution_attempt SET status='FAILED', finished_at=now(),
                        failed_stage='LEASE_RECLAIM', error_code='LEASE_EXPIRED', retryable=true
                    WHERE run_id=:id AND attempt_no=:previous AND status='IN_PROGRESS'
                    """).param("id", runId).param("previous", attemptNo - 1).update();
        }
        int inserted = jdbc.sql("""
                INSERT INTO ai_execution_attempt (run_id, attempt_no, attempt_kind, status)
                VALUES (:id, :attempt, :kind, 'IN_PROGRESS')
                ON CONFLICT (run_id, attempt_no) DO NOTHING
                """).param("id", runId).param("attempt", attemptNo)
                .param("kind", leaseReclaim ? "LEASE_RECLAIM" : "FIRST").update();
        if (inserted == 0) return;
        jdbc.sql("""
                UPDATE ai_execution_run SET status='IN_PROGRESS', attempt_count=:attempt,
                    started_at=COALESCE(started_at, now()), updated_at=now() WHERE id=:id
                """).param("id", runId).param("attempt", attemptNo).update();
        insertEvents(List.of(new EventRow(runId, attemptNo, "ACQUIRED", "RECORD_COLLECTION",
                null, null, null, null, "report:" + reportId + ":acquire:" + processingAttempt)));
    }

    public void reportProgress(Long reportId, int processingAttempt, String stage) {
        RunAttempt current = currentReportAttempt(reportId, processingAttempt);
        if (current == null) return;
        if (current.tracked()) {
            // Progress keeps the attempt alive for recordState while the lease is renewed.
            jdbc.sql("UPDATE ai_execution_run SET updated_at=now() WHERE id=:id")
                    .param("id", current.runId()).update();
        }
        insertEvents(List.of(new EventRow(current.runId(), current.eventAttemptNo(), "PROGRESS",
                stage, null, null, null, null,
                "report:" + reportId + ":" + processingAttempt + ":progress:" + stage)));
    }

    public void completeReport(Long reportId, int processingAttempt, int sufficient, int insufficient) {
        completeReport(reportId, processingAttempt, sufficient, insufficient, null);
    }

    /**
     * Closes the run with how the result text was made (AI-014). {@code LLM}: the model wrote the
     * adopted result. {@code STATIC}: the worker skipped the model and returned its fixed
     * insufficient-data result. {@code null} (older worker): call, adoption and tier stay unknown.
     */
    public void completeReport(Long reportId, int processingAttempt, int sufficient,
                               int insufficient, String generationMode) {
        RunAttempt current = currentReportAttempt(reportId, processingAttempt);
        if (current == null) return;
        if (current.tracked()) {
            int finished = jdbc.sql("""
                    UPDATE ai_execution_attempt SET status='SUCCEEDED', finished_at=now()
                    WHERE run_id=:id AND attempt_no=:attempt AND status='IN_PROGRESS'
                    """).param("id", current.runId()).param("attempt", current.attemptNo())
                    .update();
            if (finished > 0) {
                closeReportRun(current, "SUCCEEDED");
                recordReportGeneration(current, generationMode);
            }
        }
        jdbc.sql("""
                INSERT INTO ai_execution_event (run_id, attempt_no, event_type, detail_json, dedup_key)
                VALUES (:id, CAST(:attempt AS integer), 'COMPLETED',
                    jsonb_build_object('sufficient_categories', CAST(:sufficient AS integer),
                        'insufficient_categories', CAST(:insufficient AS integer)), :key)
                ON CONFLICT (dedup_key) DO NOTHING
                """).param("id", current.runId()).param("attempt", current.eventAttemptNo())
                .param("sufficient", sufficient).param("insufficient", insufficient)
                .param("key", "report:" + reportId + ":" + processingAttempt + ":complete")
                .update();
    }

    public void failReport(Long reportId, int processingAttempt, String stage,
                           String errorCode, boolean retryable) {
        RunAttempt current = currentReportAttempt(reportId, processingAttempt);
        if (current == null) return;
        if (current.tracked()) {
            int finished = jdbc.sql("""
                    UPDATE ai_execution_attempt SET status='FAILED', finished_at=now(),
                        failed_stage=:stage, error_code=:code, retryable=:retryable
                    WHERE run_id=:id AND attempt_no=:attempt AND status='IN_PROGRESS'
                    """).param("stage", stage).param("code", errorCode)
                    .param("retryable", retryable)
                    .param("id", current.runId()).param("attempt", current.attemptNo()).update();
            if (finished > 0) {
                closeReportRun(current, "FAILED");
            }
        }
        insertEvents(List.of(new EventRow(current.runId(), current.eventAttemptNo(), "FAILED",
                stage, errorCode, null, null, null,
                "report:" + reportId + ":" + processingAttempt + ":failed")));
    }

    private void recordReportGeneration(RunAttempt current, String generationMode) {
        ReportGenerationOutcome outcome = ReportGenerationOutcome.of(generationMode);
        if (outcome == null) return;
        jdbc.sql("""
                UPDATE ai_execution_run SET ai_called=:called, result_adopted=:adopted,
                    fallback_tier=:tier
                WHERE id=:id AND attempt_count=:attempt AND status='SUCCEEDED'
                """).param("called", outcome.aiCalled()).param("adopted", outcome.resultAdopted())
                .param("tier", outcome.fallbackTier()).param("id", current.runId())
                .param("attempt", current.attemptNo()).update();
    }

    private void closeReportRun(RunAttempt current, String status) {
        jdbc.sql("""
                UPDATE ai_execution_run SET status=:status, finished_at=now(), updated_at=now()
                WHERE id=:id AND attempt_count=:attempt AND status='IN_PROGRESS'
                """).param("status", status).param("id", current.runId())
                .param("attempt", current.attemptNo()).update();
    }

    private long openReportRun(Long studyId, Long sessionId, Long reportId, String trigger) {
        // Namespaced key so this lock never shares a key with other advisory locks.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", "ai_execution_report:" + reportId)
                .query((rs, row) -> 1).single();
        Long open = jdbc.sql("""
                SELECT id FROM ai_execution_run WHERE report_id=:id
                    AND feature_type='REPORT' AND status IN ('PENDING', 'IN_PROGRESS')
                FOR UPDATE
                """).param("id", reportId).query(Long.class).optional().orElse(null);
        if (open != null) return open;
        int seq = jdbc.sql("""
                SELECT COUNT(*) + 1 FROM ai_execution_run
                WHERE report_id=:id AND feature_type='REPORT'
                """).param("id", reportId).query(Integer.class).single();
        return jdbc.sql("""
                INSERT INTO ai_execution_run (run_key, feature_type, trigger_type, study_id,
                    field_session_id, report_id, status)
                VALUES (:key, 'REPORT', :trigger, :study, :session, :report, 'PENDING')
                RETURNING id
                """).param("key", "REPORT:" + reportId + ":" + seq)
                .param("trigger", trigger).param("study", studyId)
                .param("session", sessionId).param("report", reportId)
                .query(Long.class).single();
    }

    /**
     * The open run and its current attempt. The attempt is tracked for this processing attempt
     * only when its ACQUIRED record exists; otherwise the acquire record for this processing
     * attempt was lost, so the result is recorded as an event without an attempt and the run
     * state is left for the consistency check (I2) to report.
     */
    private RunAttempt currentReportAttempt(Long reportId, int processingAttempt) {
        return jdbc.sql("""
                SELECT r.id, r.attempt_count,
                    EXISTS (SELECT 1 FROM ai_execution_event e
                            WHERE e.dedup_key=:acquired AND e.run_id=r.id
                                AND e.attempt_no=r.attempt_count) AS tracked
                FROM ai_execution_run r
                WHERE r.report_id=:id AND r.feature_type='REPORT'
                    AND r.status='IN_PROGRESS'
                FOR UPDATE OF r
                """).param("id", reportId)
                .param("acquired", "report:" + reportId + ":acquire:" + processingAttempt)
                .query((rs, row) -> new RunAttempt(rs.getLong(1), rs.getInt(2),
                        rs.getBoolean(3))).optional().orElse(null);
    }

    /**
     * Checklist dedup keys. A delivery without an attempt (in-flight duplicate, reuse) is keyed
     * by its deliveryId so every such request keeps its own AI-call and fallback events.
     */
    private static String key(ChecklistStart start, String part, String suffix) {
        String key = start.attemptNo() > 0
                ? "checklist:" + start.runId() + ":" + part + ":" + start.attemptNo()
                : "checklist:" + start.runId() + ":" + start.deliveryId() + ":" + part;
        return suffix == null ? key : key + ":" + suffix;
    }

    /** One multi-row INSERT; rows already recorded under the same dedup key are skipped. */
    private void insertEvents(List<EventRow> rows) {
        StringBuilder sql = new StringBuilder("""
                INSERT INTO ai_execution_event (run_id, attempt_no, event_type, stage,
                    reason_code, fallback_tier, ai_called, detail_json, dedup_key) VALUES
                """);
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) sql.append(", ");
            sql.append("(:run").append(i).append(", CAST(:attempt").append(i)
                    .append(" AS integer), :type").append(i).append(", :stage").append(i)
                    .append(", :reason").append(i).append(", :tier").append(i)
                    .append(", CAST(:called").append(i).append(" AS boolean), ")
                    .append(rows.get(i).duration() == null ? "NULL"
                            : "jsonb_build_object('duration_ms', CAST(:duration" + i
                            + " AS bigint), 'result_adopted', CAST(:adopted" + i
                            + " AS boolean))")
                    .append(", :key").append(i).append(")");
        }
        sql.append(" ON CONFLICT (dedup_key) DO NOTHING");
        JdbcClient.StatementSpec statement = jdbc.sql(sql.toString());
        for (int i = 0; i < rows.size(); i++) {
            EventRow row = rows.get(i);
            statement = statement.param("run" + i, row.runId())
                    .param("attempt" + i, row.attemptNo())
                    .param("type" + i, row.type()).param("stage" + i, row.stage())
                    .param("reason" + i, row.reason()).param("tier" + i, row.tier())
                    .param("called" + i, row.aiCalled()).param("key" + i, row.key());
            if (row.duration() != null) {
                statement = statement.param("duration" + i, row.duration().millis())
                        .param("adopted" + i, row.duration().adopted());
            }
        }
        statement.update();
    }

    /**
     * @param attemptNo  0 when this delivery did not start an attempt (in-flight duplicate or
     *                   reuse); its events then carry a null attempt_no
     * @param adopted    whether a checklist saved by this request counts as the adopted result
     * @param deliveryId random per request, used only in dedup keys
     */
    public record ChecklistStart(long runId, int attemptNo, boolean adopted, String deliveryId) { }
    private record RunRow(long id, String status, int attemptCount, Instant startedAt) { }
    private record RunAttempt(long runId, int attemptNo, boolean tracked) {
        Integer eventAttemptNo() {
            return tracked ? attemptNo : null;
        }
    }
    private record ReportRequest(long reportId, boolean retry) { }
    private record Duration(long millis, boolean adopted) { }
    private record EventRow(long runId, Integer attemptNo, String type, String stage,
                            String reason, String tier, Boolean aiCalled, Duration duration,
                            String key) { }
}
