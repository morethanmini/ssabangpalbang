package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

public record ReportStatusResponse(
        @Schema(example = "48")
        Long reportId,
        @Schema(example = "IN_PROGRESS", allowableValues = {
                "PENDING", "IN_PROGRESS", "DONE", "FAILED"
        })
        ReportStatus status,
        @Schema(minimum = "0", maximum = "100", example = "70")
        int progressRate,
        @Schema(example = "REPORT_GENERATION", allowableValues = {
                "RECORD_COLLECTION", "STT_VALIDATION", "NORMALIZATION",
                "REPORT_GENERATION", "EVIDENCE_MAPPING", "RESULT_SAVING",
                "COMPLETED"
        })
        String progressStage,
        @Schema(example = "참여자들의 현장 의견을 분석하고 있습니다.")
        String progressMessage,
        @Schema(example = "false")
        boolean detailAvailable,
        @Schema(example = "false")
        boolean retryAvailable,
        @Schema(nullable = true)
        String failReason,
        OffsetDateTime createdAt,
        @Schema(nullable = true)
        OffsetDateTime completedAt,
        OffsetDateTime updatedAt,
        @Schema(description = "AI-014: 이 회원이 지금 재생성을 요청할 수 있으면 true(retryAvailable이고 스터디장). "
                + "재요청 횟수 상한은 없고 모두 기록된다.", example = "false")
        boolean canRequestRetry
) {

    /** 재생성 요청 가능 여부를 정하지 않는 기존 호출부와 호환한다(false). */
    public ReportStatusResponse(Long reportId, ReportStatus status, int progressRate, String progressStage,
                                String progressMessage, boolean detailAvailable, boolean retryAvailable,
                                String failReason, OffsetDateTime createdAt, OffsetDateTime completedAt,
                                OffsetDateTime updatedAt) {
        this(reportId, status, progressRate, progressStage, progressMessage, detailAvailable, retryAvailable,
                failReason, createdAt, completedAt, updatedAt, false);
    }
}
