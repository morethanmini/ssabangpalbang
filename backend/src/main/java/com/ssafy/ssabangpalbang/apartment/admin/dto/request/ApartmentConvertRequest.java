package com.ssafy.ssabangpalbang.apartment.admin.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 수동 단지를 K-apt 단지로 전환하는 요청. 대상 kaptCode는 동기화가 보류한 결손이어야 한다. */
public record ApartmentConvertRequest(
        @Schema(description = "보류된 K-apt 단지코드", example = "A10027136")
        @NotBlank(message = "K-apt 단지코드를 입력해 주세요.")
        @Pattern(regexp = KaptCodes.PATTERN, message = KaptCodes.MESSAGE)
        String kaptCode,

        @Schema(description = "결정 메모(500자 이하)", nullable = true)
        @Size(max = 500, message = "메모는 500자 이하로 입력해 주세요.")
        String note
) {
}
