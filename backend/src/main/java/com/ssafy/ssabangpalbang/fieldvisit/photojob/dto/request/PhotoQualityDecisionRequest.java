package com.ssafy.ssabangpalbang.fieldvisit.photojob.dto.request;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityDecision;
import jakarta.validation.constraints.NotNull;

public record PhotoQualityDecisionRequest(
        @NotNull(message = "decision은 RETAKE 또는 USE_AS_IS여야 합니다.")
        PhotoQualityDecision decision
) {
}
