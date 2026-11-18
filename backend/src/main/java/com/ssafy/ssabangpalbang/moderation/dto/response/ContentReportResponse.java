package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportRepository;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/** duplicate는 같은 대상을 이미 신고해 기존 신고를 돌려준 경우 true다. */
public record ContentReportResponse(
        Long reportId,
        ContentReportTargetType targetType,
        Long targetId,
        String targetPart,
        ContentReportReason reason,
        ContentReportStatus status,
        OffsetDateTime createdAt,
        boolean duplicate
) {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public static ContentReportResponse of(ContentReportRepository.Row row, boolean duplicate) {
        return new ContentReportResponse(
                row.id(),
                row.targetType(),
                row.targetId(),
                row.targetPart(),
                row.reason(),
                row.status(),
                row.createdAt().atZone(SEOUL).toOffsetDateTime(),
                duplicate
        );
    }
}
