package com.ssafy.ssabangpalbang.moderation.dto.request;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 회원 제재 부과 요청(BE-022, PM-009). 콘텐츠 조치와 별개로 부른다. */
public record MemberSanctionRequest(
        @Schema(description = "WARNING(경고) · COMMUNICATION_RESTRICTION(소통 제한)", example = "WARNING")
        @NotNull(message = "제재 종류를 선택해 주세요.")
        MemberSanctionType type,

        @Schema(description = "사유 코드(신고 사유 7종)", example = "ABUSE")
        @NotNull(message = "사유 코드를 골라 주세요.")
        ContentReportReason reasonCode,

        @Schema(description = "대상 회원에게 보이는 사유 설명(200자 이하)", example = "다른 회원을 비방하는 표현")
        @Size(max = 200, message = "회원에게 보이는 사유는 200자 이하여야 합니다.")
        String publicReason,

        @Schema(description = "내부 메모(1000자 이하, 회원에게 보이지 않음)")
        @Size(max = 1000, message = "내부 메모는 1000자 이하여야 합니다.")
        String internalMemo,

        @Schema(description = "관련 신고 판정 ID(선택)", example = "31")
        @Positive(message = "판정 ID는 양수여야 합니다.")
        Long decisionId
) {

    public String normalizedPublicReason() {
        return publicReason == null || publicReason.isBlank() ? null : publicReason.strip();
    }

    public String normalizedInternalMemo() {
        return internalMemo == null || internalMemo.isBlank() ? null : internalMemo.strip();
    }
}
