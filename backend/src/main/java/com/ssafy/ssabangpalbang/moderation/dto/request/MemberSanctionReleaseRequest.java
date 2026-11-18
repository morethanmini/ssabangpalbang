package com.ssafy.ssabangpalbang.moderation.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 회원 제재 조기 해제 요청(BE-026, PM-009). 이의 인용이면 해제 사유 앞에 "이의 인용: "을 붙여 남긴다.
 * release_reason이 200자라 접두어 몫을 빼고 190자까지 받는다.
 */
public record MemberSanctionReleaseRequest(
        @Schema(description = "해제 사유(190자 이하, 관리자용 기록. 회원 알림에는 넣지 않음)", example = "재검토 결과 비방으로 보기 어려움")
        @NotBlank(message = "해제 사유를 적어 주세요.")
        @Size(max = 190, message = "해제 사유는 190자 이하여야 합니다.")
        String reason,

        @Schema(description = "이의제기를 받아들여 해제하는지(기본 false)", example = "true")
        boolean appealAccepted
) {

    private static final String APPEAL_PREFIX = "이의 인용: ";

    public String releaseReason() {
        return appealAccepted ? APPEAL_PREFIX + reason.strip() : reason.strip();
    }
}
