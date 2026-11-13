package com.ssafy.ssabangpalbang.apartment.dto.response;

import com.ssafy.ssabangpalbang.apartment.repository.ApartmentReportRow;
import com.ssafy.ssabangpalbang.apartment.support.ReportResultJsonParser.ParsedReport;
import com.ssafy.ssabangpalbang.report.domain.ReportSummarySource;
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
        @Schema(description = "AI가 요약을 썼는지. summarySource=AI일 때만 true(생성 방식 기록 기준)")
        boolean isAiGenerated,
        boolean favoritedByMe,
        @Schema(description = "살아 있는 공개본 ID(BE-011). 공개본이 없거나 철회됐으면 null. "
                + "GET /api/v1/report-publications/{publicationId}로 연다", nullable = true)
        Long publicationId,
        @Schema(description = "요약을 쓴 주체(AI-014). AI / STATIC(의견이 없어 AI 없이 만든 고정 요약) / UNKNOWN")
        ReportSummarySource summarySource
) {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public static ApartmentReportItem from(
            ApartmentReportRow row,
            ParsedReport parsed
    ) {
        ReportSummarySource summarySource = ReportSummarySource.of(row.generationMode(), parsed.summary());
        return new ApartmentReportItem(
                row.reportId(),
                parsed.title(),
                parsed.analysisTags(),
                parsed.summary(),
                row.completedAt() == null
                        ? null
                        : row.completedAt().atZone(SEOUL).toOffsetDateTime(),
                // result_json에는 isAiGenerated가 없어(계약 밖 필드) 늘 true였다. 생성 방식 기록으로 판정한다.
                summarySource == ReportSummarySource.AI,
                row.favoritedByMe(),
                row.publicationId(),
                summarySource
        );
    }
}
