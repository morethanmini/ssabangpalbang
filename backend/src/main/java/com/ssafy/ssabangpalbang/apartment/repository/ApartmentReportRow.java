package com.ssafy.ssabangpalbang.apartment.repository;

import java.time.Instant;

/**
 * @param generationMode {@code report.generation_json ->> 'mode'}(LLM / STATIC). 옛 리포트는 null
 */
public record ApartmentReportRow(
        Long reportId,
        String resultJson,
        Instant completedAt,
        boolean favoritedByMe,
        Long publicationId,
        String generationMode
) {

    /** 생성 방식 기록이 없는 행(옛 리포트·테스트용). */
    public ApartmentReportRow(
            Long reportId,
            String resultJson,
            Instant completedAt,
            boolean favoritedByMe,
            Long publicationId
    ) {
        this(reportId, resultJson, completedAt, favoritedByMe, publicationId, null);
    }
}
