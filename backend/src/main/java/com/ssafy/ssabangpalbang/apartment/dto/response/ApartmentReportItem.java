package com.ssafy.ssabangpalbang.apartment.dto.response;

import com.ssafy.ssabangpalbang.apartment.repository.ApartmentReportRow;
import com.ssafy.ssabangpalbang.apartment.support.ReportResultJsonParser.ParsedReport;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public record ApartmentReportItem(
        Long reportId,
        String title,
        List<String> analysisTags,
        String summary,
        OffsetDateTime completedAt,
        boolean isAiGenerated,
        boolean favoritedByMe,
        @Schema(description = "살아 있는 공개본 ID(BE-011). 공개본이 없거나 철회됐으면 null. "
                + "GET /api/v1/report-publications/{publicationId}로 연다", nullable = true)
        Long publicationId
) {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public static ApartmentReportItem from(
            ApartmentReportRow row,
            ParsedReport parsed
    ) {
        return new ApartmentReportItem(
                row.reportId(),
                parsed.title(),
                parsed.analysisTags(),
                parsed.summary(),
                row.completedAt() == null
                        ? null
                        : row.completedAt().atZone(SEOUL).toOffsetDateTime(),
                parsed.aiGenerated(),
                row.favoritedByMe(),
                row.publicationId()
        );
    }
}
