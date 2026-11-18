package com.ssafy.ssabangpalbang.aiexecution.dto;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Attempt;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Event;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.RecordState;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Run;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Timeline;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 관리자 AI 실행 조회 응답(ADMIN-002 B1). 회원 식별자(memberId)는 넣지 않는다 —
 * 탈퇴 파기 시 이력의 회원 ID 처리 정책이 미정이다.
 */
public final class AiExecutionAdminResponses {

    private AiExecutionAdminResponses() {
    }

    /** 목록 한 줄. durationMs는 시작·종료가 모두 있을 때만 값이 있다(측정 불가는 null). */
    public record RunItem(
            long runId, String featureType, String triggerType, String status,
            RecordState recordState, Boolean aiCalled, Boolean resultAdopted,
            String reuseType, String fallbackTier, String firstReasonCode, String finalReasonCode,
            int attemptCount, long studyId, long fieldSessionId, Long reportId,
            Instant requestedAt, Instant startedAt, Instant finishedAt, Long durationMs
    ) {
    }

    public record RunPage(List<RunItem> content, Long nextCursor, boolean hasNext) {
    }

    /** 상세. 기존 타임라인에서 memberId·runKey를 뺀 관리자 표현이다. */
    public record Detail(RunItem run, List<Attempt> attempts, List<Event> events) {

        public static Detail from(Timeline timeline) {
            return new Detail(item(timeline.run()), timeline.attempts(), timeline.events());
        }
    }

    public static RunItem item(Run run) {
        Long duration = run.startedAt() != null && run.finishedAt() != null
                ? run.finishedAt().toEpochMilli() - run.startedAt().toEpochMilli()
                : null;
        return new RunItem(
                run.id(), run.featureType(), run.triggerType(), run.status(),
                run.recordState(), run.aiCalled(), run.resultAdopted(), run.reuseType(),
                run.fallbackTier(), run.firstReasonCode(), run.finalReasonCode(),
                run.attemptCount(), run.studyId(), run.fieldSessionId(), run.reportId(),
                run.requestedAt(), run.startedAt(), run.finishedAt(), duration
        );
    }

    /**
     * 요약. 값이 없으면 null이며 0으로 채우지 않는다. 비교 기간·도입 전 기준선은 제공하지 않는다.
     * latencyMeasuredRuns·tokenMeasuredAttempts·costMeasuredAttempts는 합계·지연이 몇 건을 근거로 했는지다.
     */
    public record Summary(
            Instant from, Instant to,
            long totalRuns,
            Map<String, Long> byFeature,
            Map<String, Long> byStatus,
            Map<String, Long> byRecordState,
            Map<String, Long> byFallbackTier,
            long aiCalledRuns,
            long resultAdoptedRuns,
            long retriedRuns,
            Latency latency,
            List<ReasonCount> topReasonCodes,
            List<ModelCount> attemptsByModel,
            Usage usage
    ) {
    }

    public record Latency(long measuredRuns, Long avgMs, Long p95Ms) {
    }

    public record ReasonCount(String reasonCode, long count) {
    }

    public record ModelCount(String modelName, long attempts) {
    }

    public record Usage(
            long tokenMeasuredAttempts, Long inputTokens, Long outputTokens,
            long costMeasuredAttempts, BigDecimal costAmount
    ) {
    }
}
