package com.ssafy.ssabangpalbang.moderation.dto.request;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ContentReportCreateRequest(
        @NotNull(message = "신고 대상 종류를 선택해 주세요.")
        ContentReportTargetType targetType,

        @NotNull(message = "신고 대상을 선택해 주세요.")
        @Positive(message = "신고 대상 ID는 양수여야 합니다.")
        Long targetId,

        @NotNull(message = "신고 사유를 선택해 주세요.")
        ContentReportReason reason,

        @Size(max = 500, message = "신고 설명은 500자 이하여야 합니다.")
        String description
) {

    /** 공백뿐인 설명은 없는 것으로 본다. */
    public String normalizedDescription() {
        return description == null || description.isBlank() ? null : description.strip();
    }
}
