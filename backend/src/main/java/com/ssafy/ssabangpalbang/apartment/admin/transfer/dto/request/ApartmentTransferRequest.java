package com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 수동 단지 삭제·이관(미리보기·실행) 요청(2026-10-26 결정 D1). 대상 아파트 조건(존재·다른 아파트·같은 시군구)은 서비스가 검사한다.
 */
public record ApartmentTransferRequest(
        @Schema(description = "이관 대상 아파트 ID(같은 시군구의 다른 아파트, K-apt·수동 모두 가능)", example = "2107")
        @NotNull(message = "이관 대상 아파트 ID를 입력해 주세요.")
        @Min(value = 1, message = "이관 대상 아파트 ID는 1 이상이어야 합니다.")
        Long targetApartmentId,

        @Schema(description = "이관 사유(1~500자). 이관 이력과 재연결 이력에 남는다", example = "K-apt에 등재된 같은 단지(2107)로 정리합니다.")
        @NotBlank(message = "이관 사유를 입력해 주세요.")
        @Size(max = 500, message = "이관 사유는 500자 이하여야 합니다.")
        String reason
) {
}
