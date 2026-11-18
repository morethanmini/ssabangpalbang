package com.ssafy.ssabangpalbang.moderation.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** version은 앱이 사용자에게 보여 준 이용 규칙 버전이다. */
public record UgcRulesAgreementRequest(
        @NotNull(message = "동의한 이용 규칙 버전을 보내 주세요.")
        @Positive(message = "이용 규칙 버전은 양수여야 합니다.")
        Integer version
) {
}
