package com.ssafy.ssabangpalbang.business.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record BusinessDeleteRequest(
        @NotNull @PositiveOrZero Long version,
        @NotBlank @Size(max = 500) String reason) {
    public BusinessDeleteRequest {
        reason = reason == null ? null : reason.strip();
    }
}
