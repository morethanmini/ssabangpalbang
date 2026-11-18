package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 결손 제외 규칙 생성 요청(S15P31F104-207). {@code scope=TRANSACTION}이면 {@code gapId}, {@code COMPLEX}면 {@code aptSeq}(+선택
 * {@code aptDong})가 필요하다(서비스가 확인한다).
 */
public record ExclusionCreateRequest(
        @Schema(description = "범위 TRANSACTION(결손 1건) 또는 COMPLEX(단지·동)", example = "COMPLEX")
        @NotBlank(message = "제외 범위를 입력해 주세요.")
        String scope,

        @Schema(description = "TRANSACTION 범위의 실거래 결손 ID", example = "5012", nullable = true)
        @Min(value = 1, message = "결손 ID는 1 이상이어야 합니다.")
        Long gapId,

        @Schema(description = "COMPLEX 범위의 aptSeq(20자 이하)", example = "11680-9999", nullable = true)
        @Size(max = 20, message = "aptSeq는 20자 이하여야 합니다.")
        String aptSeq,

        @Schema(description = "COMPLEX 범위의 동(30자 이하). 생략하면 단지 전체", example = "", nullable = true)
        @Size(max = 30, message = "aptDong은 30자 이하여야 합니다.")
        String aptDong,

        @Schema(description = "제외 사유(1~500자)", example = "오피스텔 거래가 아파트로 신고된 건")
        @NotBlank(message = "제외 사유를 입력해 주세요.")
        @Size(max = 500, message = "제외 사유는 500자 이하로 입력해 주세요.")
        String reason
) {
}
