package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 배포 시 {@code NAME_PARTIAL} 저장 거래 전환 요청(S15P31F104-226). */
public record NamePartialConversionRequest(
        @Schema(description = "사유(1~500자)", example = "match-v2 배포: 부분일치 저장 거래를 검토 필요 결손으로 옮깁니다.")
        @NotBlank(message = "전환 사유를 입력해 주세요.")
        @Size(max = 500, message = "사유는 500자 이하여야 합니다.")
        String reason
) {
}
