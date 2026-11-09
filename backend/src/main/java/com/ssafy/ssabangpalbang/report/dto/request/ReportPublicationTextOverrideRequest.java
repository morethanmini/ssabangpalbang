package com.ssafy.ssabangpalbang.report.dto.request;

import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextOverride.Action;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "BE-010 공개 전 위험 문장 가림. 공개 전 점검 textRisks에 있는 필드만 가능")
public record ReportPublicationTextOverrideRequest(
        @Schema(description = "textRisks[].fieldKey", example = "summary")
        @NotBlank @Size(max = 100) String fieldKey,
        @Schema(description = "HIDE만 지원(고정 문구로 가림). 문장 고치기는 재동의 정책 결정 후")
        @NotNull Action action
) {
}
