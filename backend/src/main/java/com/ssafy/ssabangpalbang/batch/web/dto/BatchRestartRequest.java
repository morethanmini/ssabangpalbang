package com.ssafy.ssabangpalbang.batch.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(description = "실패한 적재 Job 재시작 요청")
public record BatchRestartRequest(
        @NotBlank
        @Pattern(regexp = "\\d{8}_\\d{3}", message = "yyyyMMdd_NNN 형식이어야 합니다.")
        @Schema(description = "재시작할 실행의 runKey", example = "20261022_001")
        String runKey
) {
}
