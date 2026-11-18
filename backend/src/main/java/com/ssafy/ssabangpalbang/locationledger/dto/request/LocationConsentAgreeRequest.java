package com.ssafy.ssabangpalbang.locationledger.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LocationConsentAgreeRequest(
        @Schema(description = "동의한 위치정보 고지 문서 버전", example = "gps-location-v1")
        @NotBlank(message = "고지 버전을 입력해 주세요.")
        @Size(max = 40, message = "고지 버전은 40자 이하여야 합니다.")
        @Pattern(regexp = "^[A-Za-z0-9._-]+$", message = "고지 버전은 영문·숫자·점·밑줄·하이픈만 쓸 수 있습니다.")
        String noticeVersion
) {
}
