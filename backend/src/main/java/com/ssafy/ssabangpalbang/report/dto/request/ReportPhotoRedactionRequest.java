package com.ssafy.ssabangpalbang.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

/** FE-004 작성자 추가 가림 요청. 좌표는 앱이 보여 준 사본 이미지(EXIF 방향 적용 후) 픽셀 기준이다. */
public record ReportPhotoRedactionRequest(
        @Schema(description = "작성자가 보고 있던 최신 사본 ID. 그사이 새 사본이 생겼으면 409", example = "11")
        @NotNull @Positive Long baseDerivativeId,
        @Schema(description = "검은색으로 칠할 영역. 비우면 '가릴 곳 없음 확인'이며 REVIEW_REQUIRED 사본에서만 됩니다.")
        @NotNull @Size(max = 20) List<@NotNull @Valid Box> boxes
) {

    public record Box(
            @Schema(description = "왼쪽 위 x(px)", example = "120") @NotNull @PositiveOrZero @Max(20000) Integer x,
            @Schema(description = "왼쪽 위 y(px)", example = "340") @NotNull @PositiveOrZero @Max(20000) Integer y,
            @Schema(description = "너비(px)", example = "80") @NotNull @Positive @Max(20000) Integer width,
            @Schema(description = "높이(px)", example = "60") @NotNull @Positive @Max(20000) Integer height
    ) {
    }
}
