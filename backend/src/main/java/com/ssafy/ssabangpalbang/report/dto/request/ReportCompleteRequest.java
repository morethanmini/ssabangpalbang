package com.ssafy.ssabangpalbang.report.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "AI Report Worker 결과·근거 완료 저장 요청")
public record ReportCompleteRequest(
        @NotBlank
        @Schema(
                description = "처리권 획득 시 한 번만 발급된 불투명 Token",
                example = "opaque-one-time-token"
        )
        String processingToken,

        @NotNull
        @Min(1)
        @Schema(example = "1", minimum = "1")
        Integer processingAttempt,

        @NotNull
        @Valid
        ReportGenerationResultRequest generationResult,

        @NotNull
        @Valid
        ReportEvidenceResultRequest evidenceResult,

        @Valid
        @Schema(description = "결과 문구의 생성 방식·모델·프롬프트 버전. 구버전 Worker는 null", nullable = true)
        Generation generation
) {

    public ReportCompleteRequest(String processingToken, Integer processingAttempt,
                                 ReportGenerationResultRequest generationResult,
                                 ReportEvidenceResultRequest evidenceResult) {
        this(processingToken, processingAttempt, generationResult, evidenceResult, null);
    }

    /** LLM은 모델 정보를 담고, STATIC(의견 부족 고정 문구)은 모델·프롬프트 정보가 없다. */
    public record Generation(
            @NotNull @Pattern(regexp = "LLM|STATIC") String mode,
            @Size(max = 200) String provider,
            @Size(max = 200) String modelName,
            @Size(max = 200) String modelVersion,
            @Size(max = 200) String promptVersion
    ) {

        @JsonAnySetter
        public void rejectUnknownProperty(String name, Object value) {
            throw new IllegalArgumentException("Unexpected report contract field");
        }
    }

    @JsonAnySetter
    public void rejectUnknownProperty(String name, Object value) {
        throw new IllegalArgumentException("Unexpected report contract field");
    }

    @Override
    public String toString() {
        return "ReportCompleteRequest[processingToken=[REDACTED], "
                + "processingAttempt=" + processingAttempt
                + ", generationResult=[REDACTED], "
                + "evidenceResult=[REDACTED], "
                + "generation=" + generation + "]";
    }
}
