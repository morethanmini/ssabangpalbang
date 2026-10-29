package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

@Schema(description = "사진 초안")
public record PhotoDraftResponse(
        Long draftId,
        @Schema(description = "ANALYZING, READY, APPLIED, CANCELED")
        String status,
        Long photoFileId,
        Analysis analysis,
        @Schema(description = "추천 버전. 추천이 없으면 null", nullable = true)
        String suggestionVersion,
        List<Suggestion> suggestions,
        @Schema(description = "적용으로 만든 기록. 적용 전이면 빈 목록")
        List<PhotoDraftApplyResponse.AppliedItem> appliedRecords,
        OffsetDateTime createdAt,
        @Schema(nullable = true)
        OffsetDateTime appliedAt
) {

    @Schema(description = "AI 항목 추천 처리 상태. NOT_RUN(아직 연결 전), RUNNING, SUCCEEDED, FAILED, FALLBACK")
    public record Analysis(String state, @Schema(nullable = true) String failCode) {
    }

    public record Suggestion(
            String observationId,
            Long checklistItemId,
            String observationText,
            @Schema(nullable = true) String reason,
            @Schema(description = "LOW, MEDIUM, HIGH") String uncertainty
    ) {
    }
}
