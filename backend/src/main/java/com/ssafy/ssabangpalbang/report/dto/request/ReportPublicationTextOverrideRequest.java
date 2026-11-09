package com.ssafy.ssabangpalbang.report.dto.request;

import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextOverride.Action;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "BE-010 공개 전 위험 문장 가림·수정. 공개 전 점검 textRisks에 있는 필드만 가능")
public record ReportPublicationTextOverrideRequest(
        @Schema(description = "textRisks[].fieldKey", example = "summary")
        @NotBlank @Size(max = 100) String fieldKey,
        @Schema(description = "HIDE: 고정 문구로 가림, REPLACE: text로 고침")
        @NotNull Action action,
        @Schema(description = "REPLACE일 때 새 문장. 같은 개인정보 검사를 통과해야 한다. HIDE면 보내지 않는다")
        @Size(max = 2000) String text
) {
}
