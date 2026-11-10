package com.ssafy.ssabangpalbang.fieldvisit.dto.response;

import com.ssafy.ssabangpalbang.fieldvisit.domain.ChecklistItemSource;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "체크리스트 항목 추가 결과")
public record ChecklistItemAddResponse(
        @Schema(description = "내 체크리스트 항목 ID. 사진 초안 적용 시 이 ID로 연결한다.", example = "4012")
        Long checklistItemId,
        String category,
        String title,
        String subtitle,
        Integer displayOrder,
        String example,
        @Schema(description = "이번 요청으로 새로 추가됐으면 true, 이미 있던 항목이면 false")
        boolean added,
        @Schema(description = "항목 출처(AI-014): AI_SELECTED·DEFAULT_TEMPLATE·USER_ADDED, 기록 없으면 null",
                nullable = true)
        ChecklistItemSource itemSource
) {

    /** 출처를 모르는 기존 호출부와 호환한다. */
    public ChecklistItemAddResponse(Long checklistItemId, String category, String title, String subtitle,
                                    Integer displayOrder, String example, boolean added) {
        this(checklistItemId, category, title, subtitle, displayOrder, example, added, null);
    }
}
