package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 수동 매칭 규칙 미리보기·적용 요청(S15P31F104-207). {@code aptDong}이 없거나 빈 문자열이면 단지 전체 규칙이다.
 * 키는 앞뒤 공백을 제거해 쓴다.
 */
public record MatchRuleRequest(
        @Schema(description = "국토부 실거래 단지 일련번호 aptSeq(20자 이하)", example = "11680-4220")
        @NotBlank(message = "aptSeq를 입력해 주세요.")
        @Size(max = 20, message = "aptSeq는 20자 이하여야 합니다.")
        String aptSeq,

        @Schema(description = "동(aptDong, 30자 이하). 생략하거나 빈 문자열이면 단지 전체", example = "101", nullable = true)
        @Size(max = 30, message = "aptDong은 30자 이하여야 합니다.")
        String aptDong,

        @Schema(description = "연결할 아파트 ID", example = "3382")
        @NotNull(message = "아파트 ID를 입력해 주세요.")
        @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.")
        Long apartmentId
) {

    public String normalizedAptSeq() {
        return aptSeq == null ? "" : aptSeq.trim();
    }

    public String normalizedAptDong() {
        return aptDong == null ? "" : aptDong.trim();
    }
}
