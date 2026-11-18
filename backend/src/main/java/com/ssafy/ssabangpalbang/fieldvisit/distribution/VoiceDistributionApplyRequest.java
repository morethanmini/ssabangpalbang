package com.ssafy.ssabangpalbang.fieldvisit.distribution;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 사용자가 확인·수정·합치기·나누기를 마친 분배 결과를 항목별 TEXT 기록으로 반영한다(FE-007).
 * 미분류로 남길 문장은 보내지 않는다.
 */
@Schema(description = "음성 분배 일괄 반영 요청")
public record VoiceDistributionApplyRequest(
        @NotBlank(message = "sourceVersion은 필수입니다.")
        @Pattern(regexp = "^[0-9a-f]{64}$", message = "sourceVersion 형식이 올바르지 않습니다.")
        @Schema(description = "분배 제안 응답의 sourceVersion")
        String sourceVersion,

        @NotEmpty(message = "반영할 기록이 없습니다.")
        @Size(max = VoiceDistributionApplyService.MAX_ENTRIES, message = "한 번에 반영할 수 있는 기록은 100개 이하입니다.")
        List<@Valid @NotNull Entry> entries
) {

    public record Entry(
            @NotBlank(message = "clientRequestId는 필수입니다.")
            @Pattern(
                    regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                    message = "clientRequestId는 UUID 형식이어야 합니다."
            )
            @Schema(description = "기록 1건의 멱등 키. 같은 반영을 다시 보낼 때 그대로 쓴다", format = "uuid")
            String clientRequestId,

            @NotNull(message = "checklistItemId는 필수입니다.")
            @Positive(message = "checklistItemId는 1 이상이어야 합니다.")
            @Schema(description = "본인 체크리스트 항목 ID", example = "501")
            Long checklistItemId,

            @NotBlank(message = "textContent는 필수입니다.")
            @Size(max = 2000, message = "textContent는 2000자 이하여야 합니다.")
            @Schema(description = "사용자가 확정한 문장(수정·합치기 결과)", maxLength = 2000)
            String textContent,

            @NotEmpty(message = "출처 문장 범위가 필요합니다.")
            @Size(max = VoiceDistributionApplyService.MAX_SPANS_PER_ENTRY, message = "출처 문장 범위는 50개 이하입니다.")
            @Schema(description = "이 기록이 나온 원문 범위. 합친 문장이면 여러 개")
            List<@Valid @NotNull Span> sources
    ) {
    }

    public record Span(
            @NotNull @PositiveOrZero Integer seq,
            @NotNull @PositiveOrZero Integer charStart,
            @NotNull @Positive Integer charEnd
    ) {
    }
}
