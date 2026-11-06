package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationResult;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "신고 판정 결과")
public record ModerationDecisionResponse(
        Long decisionId,
        ContentReportTargetType targetType,
        Long targetId,
        ModerationResult result,
        ModerationContentAction contentAction,
        @Schema(description = "이번 판정으로 닫은 신고 수") int closedReportCount,
        Instant decidedAt
) {
}
