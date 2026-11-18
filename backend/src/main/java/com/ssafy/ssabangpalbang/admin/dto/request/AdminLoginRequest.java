package com.ssafy.ssabangpalbang.admin.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminLoginRequest(
        @NotBlank(message = "아이디는 필수입니다.")
        @Size(max = 50, message = "아이디는 50자 이하여야 합니다.")
        String loginId,

        @NotBlank(message = "비밀번호는 필수입니다.")
        @Size(max = 128, message = "비밀번호는 128자 이하여야 합니다.")
        String password
) {

    public AdminLoginRequest {
        if (loginId != null) {
            loginId = loginId.strip();
        }
    }
}
