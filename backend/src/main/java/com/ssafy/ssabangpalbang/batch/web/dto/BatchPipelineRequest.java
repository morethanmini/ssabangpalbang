package com.ssafy.ssabangpalbang.batch.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "적재 파이프라인(아파트 → 실거래) 수동 실행 요청")
public record BatchPipelineRequest(
        @NotBlank
        @Pattern(regexp = YEAR_MONTH_PATTERN, message = "yyyyMM 형식이어야 합니다.")
        @Schema(description = "실거래 수집 시작 계약월(포함)", example = "202107")
        String fromYm,

        @NotBlank
        @Pattern(regexp = YEAR_MONTH_PATTERN, message = "yyyyMM 형식이어야 합니다.")
        @Schema(description = "실거래 수집 종료 계약월(포함, 이번 달 이하)", example = "202610")
        String toYm
) {

    static final String YEAR_MONTH_PATTERN = "\\d{4}(0[1-9]|1[0-2])";
}
