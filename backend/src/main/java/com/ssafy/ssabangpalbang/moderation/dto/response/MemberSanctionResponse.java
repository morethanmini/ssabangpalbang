package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "회원 제재 기록(관리자용). 내부 메모가 들어 있어 회원에게 그대로 보이지 않는다")
public record MemberSanctionResponse(
        Long sanctionId,
        Long memberId,
        MemberSanctionType type,
        ContentReportReason reasonCode,
        String publicReason,
        String internalMemo,
        Long decisionId,
        Instant startsAt,
        @Schema(description = "경고는 null") Instant endsAt,
        @Schema(description = "지금 효력이 있는 소통 제한인지(시작 <= 지금 < 종료, 해제 안 됨). 경고는 false") boolean active,
        String adminLoginId,
        Instant releasedAt,
        String releaseReason,
        String policyVersion,
        Instant createdAt
) {
}
