package com.ssafy.ssabangpalbang.business.dto.request;

import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record BusinessUpdateRequest(@NotNull @PositiveOrZero Long version, @NotNull @Valid BusinessDetails details) {
}
