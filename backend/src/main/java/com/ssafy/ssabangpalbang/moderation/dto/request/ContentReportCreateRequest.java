package com.ssafy.ssabangpalbang.moderation.dto.request;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ContentReportCreateRequest(
        @NotNull(message = "신고 대상 종류를 선택해 주세요.")
        ContentReportTargetType targetType,

        @NotNull(message = "신고 대상을 선택해 주세요.")
        @Positive(message = "신고 대상 ID는 양수여야 합니다.")
        Long targetId,

        /** AI 리포트의 문구 위치(예: SUMMARY, CATEGORY:교통, OPINION:2). AI_REPORT에만 쓴다. */
        @Size(max = 100, message = "신고 문구 위치는 100자 이하여야 합니다.")
        String targetPart,

        @NotNull(message = "신고 사유를 선택해 주세요.")
        ContentReportReason reason,

        @Size(max = 500, message = "신고 설명은 500자 이하여야 합니다.")
        String description
) {

    @AssertTrue(message = "문구 위치는 AI 리포트 신고에만 보낼 수 있습니다.")
    public boolean isTargetPartAllowed() {
        return normalizedTargetPart().isEmpty() || targetType == ContentReportTargetType.AI_REPORT;
    }

    /** 문구 위치가 없으면 빈 문자열이다(DB 유니크 키에 NULL을 넣지 않으려고). */
    public String normalizedTargetPart() {
        return targetPart == null ? "" : targetPart.strip();
    }

    /** 공백뿐인 설명은 없는 것으로 본다. */
    public String normalizedDescription() {
        return description == null || description.isBlank() ? null : description.strip();
    }
}
