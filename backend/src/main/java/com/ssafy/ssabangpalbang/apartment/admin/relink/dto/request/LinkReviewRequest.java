package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 연결 검수 상태 저장 요청(S15P31F104-226). 연결 = (aptSeq, aptDong, apartmentId), {@code aptDong=''}은 단지 전체. */
public record LinkReviewRequest(
        @Schema(description = "aptSeq(20자 이하)", example = "11680-4220")
        @NotBlank(message = "aptSeq를 입력해 주세요.")
        @Size(max = 20, message = "aptSeq는 20자 이하여야 합니다.")
        String aptSeq,

        @Schema(description = "동(30자 이하). 생략하거나 빈 문자열이면 단지 전체 연결", example = "", nullable = true)
        @Size(max = 30, message = "aptDong은 30자 이하여야 합니다.")
        String aptDong,

        @Schema(description = "연결된 아파트 ID", example = "3382")
        @NotNull(message = "아파트 ID를 입력해 주세요.")
        @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.")
        Long apartmentId,

        @Schema(description = "CONFIRMED, ON_HOLD, UNREVIEWED(검수 취소)", example = "CONFIRMED")
        @NotBlank(message = "검수 상태를 입력해 주세요.")
        String status,

        @Schema(description = "메모(500자 이하)", example = "원문 도로명·준공연도 확인함", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하여야 합니다.")
        String note
) {
}
