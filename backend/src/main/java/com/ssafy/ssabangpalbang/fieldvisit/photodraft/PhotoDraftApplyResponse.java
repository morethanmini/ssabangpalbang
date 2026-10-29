package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "사진 초안 일괄 적용 결과")
public record PhotoDraftApplyResponse(
        Long draftId,
        String status,
        List<AppliedItem> records
) {

    @Schema(description = "적용한 항목 하나")
    public record AppliedItem(
            Long checklistItemId,
            @Schema(description = "사진 연결 PHOTO 기록 ID") Long photoRecordId,
            @Schema(description = "관찰문 TEXT 기록 ID") Long textRecordId,
            @Schema(description = "적용 뒤 항목 완료 여부") boolean completed
    ) {
    }
}
