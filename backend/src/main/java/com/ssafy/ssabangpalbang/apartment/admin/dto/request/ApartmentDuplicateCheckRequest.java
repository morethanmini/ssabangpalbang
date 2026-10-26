package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ApartmentDuplicateCheckRequest(
        @Schema(description = "단지명", example = "개포주공6단지")
        @NotBlank(message = "단지명을 입력해 주세요.")
        @Size(max = 200, message = "단지명은 200자 이하로 입력해 주세요.")
        String name,

        @Schema(description = "도로명 또는 지번 주소", example = "서울특별시 강남구 개포로 311")
        @NotBlank(message = "도로명 또는 지번 주소를 입력해 주세요.")
        @Size(max = 300, message = "주소는 300자 이하로 입력해 주세요.")
        String address,

        @Schema(description = "법정동코드 10자리", example = "1168010300")
        @NotNull(message = "법정동코드를 입력해 주세요.")
        @Pattern(regexp = "^[0-9]{10}$", message = "법정동코드는 숫자 10자리여야 합니다.")
        String legalDongCode
) {
}
