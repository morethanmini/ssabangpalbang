package com.ssafy.ssabangpalbang.aiexecution;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Internal timeline read for later admin APIs.
 *
 * <p>Counting rules: request and attempt counts exclude events whose attempt_no is null
 * (in-flight duplicates and reused results recorded per delivery). AI call counts include them.
 */
@Service
@RequiredArgsConstructor
public class AiExecutionQueryService {
    private final JdbcClient jdbc;
    private final AiExecutionProperties properties;

    private static final String RUN_SELECT = """
            SELECT id, run_key, feature_type, trigger_type, study_id, field_session_id,
                member_id, report_id, status, reuse_type, ai_called, result_adopted,
                fallback_tier, first_reason_code, final_reason_code, attempt_count,
                requested_at, started_at, finished_at,
                CASE WHEN status IN ('SUCCEEDED', 'FAILED') THEN 'COMPLETE'
                    WHEN updated_at < now() - make_interval(secs => CASE feature_type
                        WHEN 'REPORT' THEN :reportStale ELSE :checklistStale END)
                        THEN 'INCOMPLETE'
                    ELSE 'IN_PROGRESS' END AS record_state
            FROM ai_execution_run
            """;

    @Transactional(readOnly = true)
    public Optional<Timeline> getTimeline(long runId) {
        Optional<Run> run = findRun("WHERE id=:id", Map.of("id", runId));
        if (run.isEmpty()) return Optional.empty();
        List<Attempt> attempts = jdbc.sql("""
                SELECT attempt_no, attempt_kind, status, started_at, finished_at,
                    failed_stage, error_code, retryable, model_name, prompt_version,
                    deploy_version, input_tokens, output_tokens, cost_amount, price_version
                FROM ai_execution_attempt WHERE run_id=:id ORDER BY attempt_no
                """).param("id", runId).query((rs, row) -> new Attempt(
                rs.getInt("attempt_no"), rs.getString("attempt_kind"), rs.getString("status"),
                rs.getTimestamp("started_at").toInstant(), instant(rs, "finished_at"),
                rs.getString("failed_stage"), rs.getString("error_code"),
                (Boolean) rs.getObject("retryable"), rs.getString("model_name"),
                rs.getString("prompt_version"), rs.getString("deploy_version"),
                (Long) rs.getObject("input_tokens"), (Long) rs.getObject("output_tokens"),
                rs.getBigDecimal("cost_amount"), rs.getString("price_version"))).list();
        List<Event> events = jdbc.sql("""
                SELECT attempt_no, event_type, stage, reason_code, fallback_tier, ai_called,
                    CAST(detail_json AS TEXT) AS detail_json, occurred_at
                FROM ai_execution_event WHERE run_id=:id ORDER BY occurred_at, id
                """).param("id", runId).query((rs, row) -> new Event(
                (Integer) rs.getObject("attempt_no"), rs.getString("event_type"),
                rs.getString("stage"), rs.getString("reason_code"),
                rs.getString("fallback_tier"), (Boolean) rs.getObject("ai_called"),
                rs.getString("detail_json"), rs.getTimestamp("occurred_at").toInstant())).list();
        return Optional.of(new Timeline(run.get(), attempts, events));
    }

    // The three lookups below run inside the caller's read transaction without their own
    // transactional proxy, so a failed lookup cannot mark the caller's transaction rollback-only.
    // PRECONDITION: a failed statement aborts the whole PostgreSQL transaction, so callers must
    // make these the LAST database access of their transaction (see AiGenerationDisplayService).

    /** The newest run of a report (a retry opens a new run, so the newest one is current). */
    public Optional<Run> findLatestReportRun(long reportId) {
        return findRun("""
                WHERE feature_type='REPORT' AND report_id=:report
                ORDER BY id DESC LIMIT 1
                """, Map.of("report", reportId));
    }

    /**
     * The run that produced the member's saved checklist: succeeded, its result adopted and not a
     * reuse of an existing or concurrent result. Reuse runs only point at a result made earlier.
     */
    public Optional<Run> findChecklistResultRun(long sessionId, long memberId) {
        return findRun("""
                WHERE feature_type='CHECKLIST' AND field_session_id=:session
                    AND member_id=:member AND status='SUCCEEDED'
                    AND result_adopted IS TRUE AND reuse_type IS NULL
                ORDER BY finished_at DESC NULLS LAST, id DESC LIMIT 1
                """, Map.of("session", sessionId, "member", memberId));
    }

    /** {@code report.generation_json.mode} sent by the worker on completion (null for old reports). */
    public Optional<String> findReportGenerationMode(long reportId) {
        return jdbc.sql("SELECT generation_json ->> 'mode' FROM report WHERE id=:id")
                .param("id", reportId).query(String.class).optional();
    }

    private Optional<Run> findRun(String condition, Map<String, Object> params) {
        JdbcClient.StatementSpec spec = jdbc.sql(RUN_SELECT + condition)
                .param("reportStale", (double) properties.reportStaleAfter().toSeconds())
                .param("checklistStale", (double) properties.checklistStaleAfter().toSeconds());
        for (Map.Entry<String, Object> param : params.entrySet()) {
            spec = spec.param(param.getKey(), param.getValue());
        }
        return spec.query((rs, row) -> new Run(
                rs.getLong("id"), rs.getString("run_key"), rs.getString("feature_type"),
                rs.getString("trigger_type"), rs.getLong("study_id"),
                rs.getLong("field_session_id"), (Long) rs.getObject("member_id"),
                (Long) rs.getObject("report_id"), rs.getString("status"),
                rs.getString("reuse_type"), (Boolean) rs.getObject("ai_called"),
                (Boolean) rs.getObject("result_adopted"), rs.getString("fallback_tier"),
                rs.getString("first_reason_code"), rs.getString("final_reason_code"),
                rs.getInt("attempt_count"), rs.getTimestamp("requested_at").toInstant(),
                instant(rs, "started_at"), instant(rs, "finished_at"),
                RecordState.valueOf(rs.getString("record_state")))).optional();
    }

    private static Instant instant(java.sql.ResultSet rs, String name)
            throws java.sql.SQLException {
        java.sql.Timestamp value = rs.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }

    /**
     * COMPLETE: the run reached SUCCEEDED or FAILED. IN_PROGRESS: still open within the stale
     * window. INCOMPLETE: open past the stale window, i.e. a lost record or an abandoned execution;
     * show its result as unknown. A missing run, or a COMPLETE run that disagrees with the report
     * table, is not visible here; db/ops/ai_execution_consistency_check.sql finds those.
     */
    public enum RecordState { COMPLETE, IN_PROGRESS, INCOMPLETE }

    public record Timeline(Run run, List<Attempt> attempts, List<Event> events) { }
    public record Run(long id, String runKey, String featureType, String triggerType,
                      long studyId, long fieldSessionId, Long memberId, Long reportId,
                      String status, String reuseType, Boolean aiCalled, Boolean resultAdopted,
                      String fallbackTier, String firstReasonCode, String finalReasonCode,
                      int attemptCount, Instant requestedAt, Instant startedAt, Instant finishedAt,
                      RecordState recordState) { }
    public record Attempt(int attemptNo, String attemptKind, String status,
                          Instant startedAt, Instant finishedAt, String failedStage,
                          String errorCode, Boolean retryable, String modelName,
                          String promptVersion, String deployVersion, Long inputTokens,
                          Long outputTokens, java.math.BigDecimal costAmount,
                          String priceVersion) { }
    public record Event(Integer attemptNo, String eventType, String stage,
                        String reasonCode, String fallbackTier, Boolean aiCalled,
                        String detailJson, Instant occurredAt) { }
}
