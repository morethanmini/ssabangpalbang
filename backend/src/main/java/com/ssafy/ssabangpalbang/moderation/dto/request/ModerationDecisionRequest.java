package com.ssafy.ssabangpalbang.moderation.dto.request;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationResult;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 신고 판정 요청(BE-022, PM-009). 대상별 허용 조치는 서비스가 검사한다. */
public record ModerationDecisionRequest(
        @Schema(description = "ACTIONED(조치) · DISMISSED(위반 아님)", example = "ACTIONED")
        @NotNull(message = "판정 결과를 선택해 주세요.")
        ModerationResult result,

        @Schema(description = "NONE · HIDE · DELETE · RESTORE(숨김 되돌리기). 기각이면 NONE만", example = "HIDE")
        @NotNull(message = "콘텐츠 조치를 선택해 주세요.")
        ModerationContentAction contentAction,

        @Schema(description = "사유 코드(신고 사유 7종). 조치면 필수(RESTORE 제외)", example = "ABUSE")
        ContentReportReason reasonCode,

        @Schema(description = "대상 회원에게 보이는 사유 설명(200자 이하)", example = "다른 회원을 비방하는 표현")
        @Size(max = 200, message = "회원에게 보이는 사유는 200자 이하여야 합니다.")
        String publicReason,

        @Schema(description = "내부 메모(1000자 이하, 회원에게 보이지 않음)")
        @Size(max = 1000, message = "내부 메모는 1000자 이하여야 합니다.")
        String internalMemo
) {

    @AssertTrue(message = "위반 아님으로 판정하면 콘텐츠 조치는 없음만 고를 수 있습니다.")
    public boolean isDismissedWithoutAction() {
        return result != ModerationResult.DISMISSED || contentAction == ModerationContentAction.NONE;
    }

    /** 숨김 되돌리기는 위반 사유가 아니라 이전 조치를 거두는 것이라 사유 코드가 없어도 된다. */
    @AssertTrue(message = "조치로 판정하면 사유 코드를 골라 주세요.")
    public boolean isReasonGivenForAction() {
        return result != ModerationResult.ACTIONED || contentAction == ModerationContentAction.RESTORE || reasonCode != null;
    }

    public String normalizedPublicReason() {
        return blankToNull(publicReason);
    }

    public String normalizedInternalMemo() {
        return blankToNull(internalMemo);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
