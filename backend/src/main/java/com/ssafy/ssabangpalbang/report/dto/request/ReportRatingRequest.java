package com.ssafy.ssabangpalbang.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ReportRatingRequest(
        @Schema(description = "별점 1~5", example = "4")
        @NotNull @Min(1) @Max(5) Integer score
) {
}
