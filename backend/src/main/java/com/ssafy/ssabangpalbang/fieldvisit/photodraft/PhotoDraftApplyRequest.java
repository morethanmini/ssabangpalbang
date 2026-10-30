package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 사용자가 고르고 고친 항목을 한 번에 적용한다(BE-076). 고르지 않은 항목은 보내지 않는다.
 */
@Schema(description = "사진 초안 일괄 적용 요청")
public record PhotoDraftApplyRequest(
        @NotBlank(message = "applyRequestId는 필수입니다.")
        @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$", message = "applyRequestId는 UUID 형식이어야 합니다.")
        @Schema(description = "적용 멱등 키. 응답을 못 받아 다시 보낼 때 그대로 쓴다", format = "uuid")
        String applyRequestId,

        @Size(max = 64, message = "suggestionVersion 형식이 올바르지 않습니다.")
        @Schema(description = "조회 때 받은 추천 버전. 추천(observationId)을 쓴 항목이 있을 때만 필요", nullable = true)
        String suggestionVersion,

        @NotEmpty(message = "적용할 항목이 없습니다.")
        @Size(max = PhotoDraftApplyService.MAX_ENTRIES, message = "한 번에 적용할 수 있는 항목은 50개 이하입니다.")
        List<@Valid @NotNull Entry> entries
) {

    public record Entry(
            @NotNull(message = "checklistItemId는 필수입니다.")
            @Positive(message = "checklistItemId는 1 이상이어야 합니다.")
            @Schema(description = "본인 체크리스트 항목 ID", example = "501")
            Long checklistItemId,

            @NotBlank(message = "observationText는 필수입니다.")
            @Size(max = 2000, message = "observationText는 2000자 이하여야 합니다.")
            @Schema(description = "사용자가 확정한 관찰문", maxLength = 2000)
            String observationText,

            @Size(max = 50, message = "observationId는 50자 이하여야 합니다.")
            @Schema(description = "추천을 고쳐 쓴 경우 그 추천의 관찰 ID. 직접 고른 항목이면 null", nullable = true)
            String observationId,

            @NotNull(message = "complete는 필수입니다.")
            @Schema(description = "true면 항목을 완료로 바꾼다. false면 완료 상태를 건드리지 않는다")
            Boolean complete
    ) {
    }
}
