package com.ssafy.ssabangpalbang.business.dto.request;

import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record BusinessStatusChangeRequest(
        @NotNull @PositiveOrZero Long version,
        @NotNull BusinessStatus status,
        @NotBlank @Size(max = 500) String reason) {
    public BusinessStatusChangeRequest {
        reason = reason == null ? null : reason.strip();
    }
}
