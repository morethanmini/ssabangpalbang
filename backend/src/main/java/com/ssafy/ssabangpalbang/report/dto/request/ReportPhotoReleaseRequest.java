package com.ssafy.ssabangpalbang.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

/** S15P31F104-289 자동으로 가린 상자 중 잘못 가린 것을 골라 가리기를 취소해 달라는 요청. */
public record ReportPhotoReleaseRequest(
        @Schema(description = "작성자가 보고 있던 최신 사본 ID. 그사이 새 사본이 생겼으면 409", example = "11")
        @NotNull @Positive Long baseDerivativeId,
        @Schema(description = "풀 상자. review의 detectedBoxes에서 releasable=true인 것의 kind·index")
        @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid BoxRef> boxes
) {

    public record BoxRef(
            @Schema(description = "FACE 또는 PLATE", example = "FACE") @NotNull @Pattern(regexp = "^(FACE|PLATE)$") String kind,
            @Schema(description = "같은 kind 안의 순서(0부터)", example = "0") @NotNull @PositiveOrZero @Max(199) Integer index
    ) {
    }
}
