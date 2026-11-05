package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * field-visit.photo-job.result.v1 메시지. Kafka key는 jobId다.
 *
 * <p>status별 필수 필드: PROCESSING(startedAt), COMPLETED(completedAt + 단계별 결과:
 * QUALITY_CHECK는 quality, OBSERVATION은 observation, ITEM_SUGGESTION은 suggestion),
 * FAILED(failCode, failReason, retryable, failedAt). 분석 단계는 schemaVersion 2다.</p>
 */
public record PhotoJobResultMessage(
        Integer schemaVersion,
        String jobId,
        Integer attemptNo,
        PhotoJobStage stage,
        Status status,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        Quality quality,
        String failCode,
        String failReason,
        Boolean retryable,
        OffsetDateTime failedAt,
        Observation observation,
        Suggestion suggestion
) {

    public enum Status {
        PROCESSING,
        COMPLETED,
        FAILED
    }

    /** AI-004·AI-005 결과 구분. 실패는 status FAILED로 온다. */
    public enum AnalysisState {
        SUCCEEDED,
        FALLBACK
    }

    /** 추적용 메타데이터. suggestionVersion과 별개다. */
    public record Meta(String model, String promptVersion) {
    }

    public record ObservationItem(String observationId, String text) {
    }

    public record Observation(AnalysisState state, List<ObservationItem> observations, Meta meta) {
    }

    public record SuggestionItem(
            String observationId,
            Long checklistItemId,
            String observationText,
            String reason,
            String uncertainty
    ) {
    }

    public record Suggestion(AnalysisState state, List<SuggestionItem> suggestions, Meta meta) {
    }

    public record Quality(
            PhotoQualityVerdict verdict,
            List<String> issues,
            PhotoCaptionPolicy captionPolicy,
            String criteriaVersion
    ) {
    }
}
