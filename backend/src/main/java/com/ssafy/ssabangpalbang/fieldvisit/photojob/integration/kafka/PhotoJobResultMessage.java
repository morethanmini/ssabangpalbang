package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * field-visit.photo-job.result.v1 메시지. Kafka key는 jobId다.
 *
 * <p>status별 필수 필드: PROCESSING(startedAt), COMPLETED(completedAt, quality),
 * FAILED(failCode, failReason, retryable, failedAt).</p>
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
        OffsetDateTime failedAt
) {

    public enum Status {
        PROCESSING,
        COMPLETED,
        FAILED
    }

    public record Quality(
            PhotoQualityVerdict verdict,
            List<String> issues,
            PhotoCaptionPolicy captionPolicy,
            String criteriaVersion
    ) {
    }
}
