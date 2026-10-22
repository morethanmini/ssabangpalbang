package com.ssafy.ssabangpalbang.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Locale;

public record LoginRequest(
        @NotBlank(message = "이메일은 필수입니다.")
        @Email(message = "올바른 이메일 형식이 아닙니다.")
        @Size(max = 255, message = "이메일은 255자 이하여야 합니다.")
        String email,

        @NotBlank(message = "비밀번호는 필수입니다.")
        String password,

        // 탈퇴 유예 중인 계정을 복구하고 로그인할지 여부. 생략하면 false.
        Boolean restoreWithdrawal
) {

    public LoginRequest {
        if (email != null) {
            email = email.strip();
        }
    }

    public String normalizedEmail() {
        return email.toLowerCase(Locale.ROOT);
    }

    public boolean restoreWithdrawalOrDefault() {
        return Boolean.TRUE.equals(restoreWithdrawal);
    }
}
