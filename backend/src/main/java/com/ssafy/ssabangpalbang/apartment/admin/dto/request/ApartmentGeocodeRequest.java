package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ApartmentGeocodeRequest(
        @Schema(description = "검색할 도로명 또는 지번 주소", example = "서울특별시 강남구 개포로 311")
        @NotBlank(message = "주소를 입력해 주세요.")
        @Size(max = 300, message = "주소는 300자 이하로 입력해 주세요.")
        String address
) {
}
