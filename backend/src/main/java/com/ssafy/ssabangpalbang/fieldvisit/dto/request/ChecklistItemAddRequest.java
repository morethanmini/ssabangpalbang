package com.ssafy.ssabangpalbang.fieldvisit.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "전체 체크리스트 목록의 항목을 진행 중 임장 체크리스트에 추가하는 요청")
public record ChecklistItemAddRequest(
        @NotBlank(message = "itemCode는 필수입니다.")
        @Size(max = 64, message = "itemCode는 64자 이하여야 합니다.")
        @Schema(description = "전체 체크리스트 목록의 항목 코드", example = "PARKING_ENTRY_SAFETY")
        String itemCode
) {
}
