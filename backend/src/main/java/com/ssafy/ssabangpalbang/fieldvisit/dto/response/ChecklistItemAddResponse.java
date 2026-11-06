package com.ssafy.ssabangpalbang.fieldvisit.dto.response;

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
        boolean added
) {
}
