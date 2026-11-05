package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.RecordState;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Detail;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Latency;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.ModelCount;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.ReasonCount;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.RunItem;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.RunPage;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Summary;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Usage;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 AI 실행 조회(ADMIN-002 B1). 읽기 전용이며 A0 기록 테이블만 본다.
 * 필터 값은 허용 목록으로 검증하고 SQL에는 바인딩으로만 넣는다.
 */
@Service
@RequiredArgsConstructor
public class AiExecutionAdminQueryService {

    static final Set<String> FEATURES = Set.of("CHECKLIST", "REPORT");
    static final Set<String> STATUSES = Set.of("PENDING", "IN_PROGRESS", "SUCCEEDED", "FAILED");
    static final Set<String> FALLBACK_TIERS = Set.of("NONE", "CATALOG", "HARDCODED", "DETERMINISTIC");
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    /** 완료(SUCCEEDED·FAILED)가 아닌 실행이 갱신 없이 오래 열려 있으면 INCOMPLETE. A0 조회와 같은 규칙이다. */
    private static final String RECORD_STATE = """
            CASE WHEN r.status IN ('SUCCEEDED', 'FAILED') THEN 'COMPLETE'
                WHEN r.updated_at < now() - make_interval(secs => CASE r.feature_type
                    WHEN 'REPORT' THEN :reportStale ELSE :checklistStale END)
                    THEN 'INCOMPLETE'
                ELSE 'IN_PROGRESS' END""";

    /**
     * 요약의 폴백 단계 키. 기존 결과를 재사용한 실행(EXISTING_RESULT)은 생성하지 않아 단계가 없으므로
     * unknown이 아니라 REUSED로 센다(캐시 사례가 결과 불명으로 섞이지 않게).
     */
    private static final String FALLBACK_TIER_KEY = """
            COALESCE(r.fallback_tier, CASE WHEN r.reuse_type IS NOT NULL THEN 'REUSED' ELSE 'UNKNOWN' END)""";

    private final JdbcClient jdbc;
    private final AiExecutionProperties properties;
    private final AiExecutionQueryService timelineService;

    public record Filter(
            String featureType, String status, String recordState, String fallbackTier,
            OffsetDateTime from, OffsetDateTime to
    ) {
    }

    @Transactional(readOnly = true)
    public RunPage list(Filter filter, Long cursor, Integer size) {
        validate(filter);
        int limit = size == null ? DEFAULT_SIZE : size;
        if (limit < 1 || limit > MAX_SIZE || (cursor != null && cursor < 1)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        Where where = where(filter);
        String sql = "SELECT r.*, " + RECORD_STATE + " AS record_state FROM ai_execution_run r"
                + where.sql + (cursor == null ? "" : " AND r.id < :cursor")
                + " ORDER BY r.id DESC LIMIT :limit";
        Map<String, Object> params = new LinkedHashMap<>(where.params);
        if (cursor != null) {
            params.put("cursor", cursor);
        }
        params.put("limit", limit + 1);
        List<RunItem> rows = jdbc.sql(sql).params(params).query(this::mapItem).list();
        boolean hasNext = rows.size() > limit;
        List<RunItem> page = hasNext ? rows.subList(0, limit) : rows;
        Long nextCursor = hasNext ? page.get(page.size() - 1).runId() : null;
        return new RunPage(List.copyOf(page), nextCursor, hasNext);
    }

    @Transactional(readOnly = true)
    public Detail get(long runId) {
        return timelineService.getTimeline(runId)
                .map(Detail::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Summary summary(Filter filter) {
        validate(filter);
        Where where = where(filter);
        Map<String, Object> params = where.params;
        String from = " FROM ai_execution_run r" + where.sql;

        long[] totals = jdbc.sql("""
                SELECT count(*) AS total,
                    count(*) FILTER (WHERE r.ai_called) AS ai_called,
                    count(*) FILTER (WHERE r.result_adopted) AS adopted,
                    count(*) FILTER (WHERE r.attempt_count > 1) AS retried""" + from)
                .params(params).query((rs, n) -> new long[]{
                        rs.getLong("total"), rs.getLong("ai_called"),
                        rs.getLong("adopted"), rs.getLong("retried")}).single();

        Latency latency = jdbc.sql("""
                SELECT count(*) AS n,
                    avg(extract(epoch FROM (r.finished_at - r.started_at)) * 1000) AS avg_ms,
                    percentile_cont(0.95) WITHIN GROUP (
                        ORDER BY extract(epoch FROM (r.finished_at - r.started_at)) * 1000) AS p95_ms""" + from
                + " AND r.status IN ('SUCCEEDED', 'FAILED')"
                + " AND r.started_at IS NOT NULL AND r.finished_at IS NOT NULL")
                .params(params).query((rs, n) -> new Latency(
                        rs.getLong("n"), roundedLong(rs, "avg_ms"), roundedLong(rs, "p95_ms"))).single();

        List<ReasonCount> reasons = jdbc.sql(
                "SELECT r.final_reason_code AS k, count(*) AS c" + from
                        + " AND r.final_reason_code IS NOT NULL GROUP BY r.final_reason_code"
                        + " ORDER BY c DESC, k LIMIT 10")
                .params(params).query((rs, n) -> new ReasonCount(rs.getString("k"), rs.getLong("c"))).list();

        List<ModelCount> models = jdbc.sql(
                "SELECT COALESCE(a.model_name, 'unknown') AS k, count(*) AS c"
                        + " FROM ai_execution_attempt a JOIN ai_execution_run r ON r.id = a.run_id"
                        + where.sql + " GROUP BY 1 ORDER BY c DESC, k LIMIT 20")
                .params(params).query((rs, n) -> new ModelCount(rs.getString("k"), rs.getLong("c"))).list();

        Usage usage = jdbc.sql("""
                SELECT count(*) FILTER (WHERE a.input_tokens IS NOT NULL OR a.output_tokens IS NOT NULL) AS tm,
                    sum(a.input_tokens) AS it, sum(a.output_tokens) AS ot,
                    count(*) FILTER (WHERE a.cost_amount IS NOT NULL) AS cm,
                    sum(a.cost_amount) AS cost
                FROM ai_execution_attempt a JOIN ai_execution_run r ON r.id = a.run_id""" + where.sql)
                .params(params).query((rs, n) -> new Usage(
                        rs.getLong("tm"), exactLong(rs, "it"), exactLong(rs, "ot"),
                        rs.getLong("cm"), rs.getBigDecimal("cost"))).single();

        return new Summary(
                filter.from() == null ? null : filter.from().toInstant(),
                filter.to() == null ? null : filter.to().toInstant(),
                totals[0],
                groupCount("r.feature_type", from, params),
                groupCount("r.status", from, params),
                groupCount(RECORD_STATE, from, params),
                groupCount(FALLBACK_TIER_KEY, from, params),
                totals[1], totals[2], totals[3], latency, reasons, models, usage);
    }

    private Map<String, Long> groupCount(String keyExpr, String from, Map<String, Object> params) {
        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.sql("SELECT " + keyExpr + " AS k, count(*) AS c" + from + " GROUP BY 1 ORDER BY 1")
                .params(params).query((rs, n) -> {
                    result.put(rs.getString("k"), rs.getLong("c"));
                    return null;
                }).list();
        return result;
    }

    /** sum(bigint)는 numeric으로 오므로 BigDecimal로 읽는다. 값이 없으면 null(0으로 채우지 않는다). */
    private static Long exactLong(ResultSet rs, String name) throws SQLException {
        BigDecimal value = rs.getBigDecimal(name);
        return value == null ? null : value.longValueExact();
    }

    private static Long roundedLong(ResultSet rs, String name) throws SQLException {
        BigDecimal value = rs.getBigDecimal(name);
        return value == null ? null : value.setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    private record Where(String sql, Map<String, Object> params) {
    }

    /** 필터 조건과 A0 stale 기준 바인딩. 모든 쿼리가 별칭 r을 쓴다. */
    private Where where(Filter filter) {
        StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("reportStale", (double) properties.reportStaleAfter().toSeconds());
        params.put("checklistStale", (double) properties.checklistStaleAfter().toSeconds());
        if (filter.featureType() != null) {
            sql.append(" AND r.feature_type = :featureType");
            params.put("featureType", filter.featureType());
        }
        if (filter.status() != null) {
            sql.append(" AND r.status = :status");
            params.put("status", filter.status());
        }
        if (filter.fallbackTier() != null) {
            sql.append(" AND r.fallback_tier = :fallbackTier");
            params.put("fallbackTier", filter.fallbackTier());
        }
        if (filter.recordState() != null) {
            sql.append(" AND (").append(RECORD_STATE).append(") = :recordState");
            params.put("recordState", filter.recordState());
        }
        if (filter.from() != null) {
            sql.append(" AND r.requested_at >= :from");
            params.put("from", filter.from());
        }
        if (filter.to() != null) {
            sql.append(" AND r.requested_at <= :to");
            params.put("to", filter.to());
        }
        return new Where(sql.toString(), params);
    }

    private void validate(Filter filter) {
        if (!allowed(filter.featureType(), FEATURES)
                || !allowed(filter.status(), STATUSES)
                || !allowed(filter.fallbackTier(), FALLBACK_TIERS)
                || !allowed(filter.recordState(), recordStates())
                || (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to()))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private static boolean allowed(String value, Set<String> allowed) {
        return value == null || allowed.contains(value);
    }

    private static Set<String> recordStates() {
        Set<String> states = new java.util.HashSet<>();
        for (RecordState state : RecordState.values()) {
            states.add(state.name());
        }
        return states;
    }

    private RunItem mapItem(ResultSet rs, int rowNum) throws SQLException {
        Instant started = instant(rs, "started_at");
        Instant finished = instant(rs, "finished_at");
        Long duration = started != null && finished != null
                ? finished.toEpochMilli() - started.toEpochMilli()
                : null;
        return new RunItem(
                rs.getLong("id"), rs.getString("feature_type"), rs.getString("trigger_type"),
                rs.getString("status"), RecordState.valueOf(rs.getString("record_state")),
                (Boolean) rs.getObject("ai_called"), (Boolean) rs.getObject("result_adopted"),
                rs.getString("reuse_type"), rs.getString("fallback_tier"),
                rs.getString("first_reason_code"), rs.getString("final_reason_code"),
                rs.getInt("attempt_count"), rs.getLong("study_id"), rs.getLong("field_session_id"),
                (Long) rs.getObject("report_id"), rs.getTimestamp("requested_at").toInstant(),
                started, finished, duration);
    }

    private static Instant instant(ResultSet rs, String name) throws SQLException {
        Timestamp value = rs.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }
}
