package com.ssafy.ssabangpalbang.fieldvisit.photojob.dto.response;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityDecision;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 사진 처리 작업 상태다. {@code quality}는 품질 점검이 끝난 뒤에만 채워진다.
 */
public record PhotoJobStatusResponse(
        String jobId,
        Long recordId,
        PhotoJobStage stage,
        PhotoJobStatus status,
        int attemptNo,
        @Schema(nullable = true)
        Quality quality,
        @Schema(nullable = true)
        PhotoQualityDecision userDecision,
        @Schema(nullable = true)
        OffsetDateTime decidedAt,
        @Schema(nullable = true)
        String failCode,
        boolean canRetry,
        boolean canCancel,
        OffsetDateTime requestedAt,
        @Schema(nullable = true)
        OffsetDateTime completedAt
) {

    public record Quality(
            PhotoQualityVerdict verdict,
            List<String> issues,
            PhotoCaptionPolicy captionPolicy,
            String criteriaVersion
    ) {
    }

    public static PhotoJobStatusResponse from(PhotoJob job, int maxUserRetries) {
        return from(job, job.getFieldRecordId(), maxUserRetries);
    }

    /** BE-076: 같은 사진을 여러 항목이 함께 쓰는 작업이면, 응답의 recordId는 조회한 기록으로 둔다. */
    public static PhotoJobStatusResponse from(PhotoJob job, Long recordId, int maxUserRetries) {
        Quality quality = job.getQualityVerdict() == null
                ? null
                : new Quality(
                        job.getQualityVerdict(),
                        job.qualityIssueList(),
                        job.getCaptionPolicy(),
                        job.getCriteriaVersion()
                );
        boolean canRetry = job.getStatus() == PhotoJobStatus.FAILED
                && job.isRetryable()
                && job.getRetryCount() < maxUserRetries;
        return new PhotoJobStatusResponse(
                job.getJobId(),
                recordId,
                job.getStage(),
                job.getStatus(),
                job.getAttemptNo(),
                quality,
                job.getUserDecision(),
                job.getDecidedAt(),
                job.getFailCode(),
                canRetry,
                job.isCancelable(),
                job.getRequestedAt(),
                job.getCompletedAt()
        );
    }
}
