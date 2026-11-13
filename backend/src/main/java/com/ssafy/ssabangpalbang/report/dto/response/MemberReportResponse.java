package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.report.domain.ReportSummarySource;
import com.ssafy.ssabangpalbang.report.repository.MemberReportRow;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public record MemberReportResponse(
        Long reportId,
        String title,
        String summary,
        List<String> analysisTags,
        ApartmentSummary apartment,
        StudySummary study,
        String status,
        boolean favoritedByMe,
        boolean canViewEvidence,
        OffsetDateTime completedAt,
        @Schema(description = "요약을 쓴 주체(AI-014). AI=AI 요약, STATIC=의견이 없어 AI 없이 만든 고정 요약"
                + "(화면은 요약 원문 대신 안내 문구), UNKNOWN=생성 방식 기록 없음")
        ReportSummarySource summarySource
) {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public static MemberReportResponse from(
            MemberReportRow row,
            String title,
            String summary,
            List<String> analysisTags
    ) {
        return new MemberReportResponse(
                row.getReportId(),
                title,
                summary,
                analysisTags,
                new ApartmentSummary(
                        row.getApartmentId(),
                        row.getApartmentName()
                ),
                new StudySummary(
                        row.getStudyId(),
                        row.getStudyTitle(),
                        toOffsetDateTime(row.getVisitedAt()),
                        row.getParticipantCount()
                ),
                row.getStatus(),
                Boolean.TRUE.equals(row.getFavoritedByMe()),
                Boolean.TRUE.equals(row.getCanViewEvidence()),
                toOffsetDateTime(row.getCompletedAt()),
                ReportSummarySource.of(row.getGenerationMode(), summary)
        );
    }

    private static OffsetDateTime toOffsetDateTime(
            java.time.Instant instant
    ) {
        return instant == null
                ? null
                : instant.atZone(SEOUL).toOffsetDateTime();
    }

    public record ApartmentSummary(
            Long apartmentId,
            String name
    ) {
    }

    public record StudySummary(
            Long studyId,
            String title,
            OffsetDateTime visitedAt,
            long participantCount
    ) {
    }
}
