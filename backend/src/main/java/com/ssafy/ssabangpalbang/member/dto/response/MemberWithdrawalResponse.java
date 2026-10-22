package com.ssafy.ssabangpalbang.member.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;

@Schema(description = "회원 탈퇴 결과")
public record MemberWithdrawalResponse(
        @Schema(description = "탈퇴 처리된 회원 ID", example = "1")
        Long memberId,
        @Schema(
                description = "회원 탈퇴 처리 시각",
                example = "2026-07-24T15:45:00+09:00"
        )
        OffsetDateTime withdrawnAt,
        @Schema(
                description = "개인정보 파기 예정 시각. 이 시각 전에 로그인하면 계정을 복구할 수 있습니다.",
                example = "2026-08-07T15:45:00+09:00"
        )
        OffsetDateTime purgeScheduledAt
) {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public static MemberWithdrawalResponse of(
            Long memberId,
            Instant withdrawnAt,
            Instant purgeScheduledAt
    ) {
        return new MemberWithdrawalResponse(
                memberId,
                OffsetDateTime.ofInstant(withdrawnAt, SEOUL),
                OffsetDateTime.ofInstant(purgeScheduledAt, SEOUL)
        );
    }
}
