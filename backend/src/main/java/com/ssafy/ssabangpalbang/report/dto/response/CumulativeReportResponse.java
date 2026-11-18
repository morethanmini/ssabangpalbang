package com.ssafy.ssabangpalbang.report.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * AI-011(S15P31F104-49) 같은 단지 누적 리포트. 원본 리포트를 덮어쓰지 않는 조회 시점 파생 결과다.
 */
@Schema(description = "같은 단지의 여러 방문 리포트를 방문일별로 모은 누적 리포트")
public record CumulativeReportResponse(
        @Schema(description = "아파트 ID", example = "1")
        Long apartmentId,
        @Schema(description = "합친 방문 리포트 수(최근 10개까지)", example = "3")
        int visitCount,
        @Schema(description = "가장 이른 방문일. 리포트가 없으면 null", example = "2026-09-01")
        LocalDate firstVisitedOn,
        @Schema(description = "가장 최근 방문일. 리포트가 없으면 null", example = "2026-10-20")
        LocalDate lastVisitedOn,
        @Schema(description = "출처 방문 리포트(최근 방문순)")
        List<Visit> visits,
        @Schema(description = "분야별 누적 의견. 반복 주의·상충·최근 변화가 있는 분야가 먼저 온다")
        List<Category> categories,
        @Schema(description = "이 누적본을 만든 시각. 저장하지 않고 조회할 때마다 만든다")
        OffsetDateTime generatedAt,
        @Schema(description = "누적 규칙 버전과 출처 리포트 ID·방문일·완료 시각으로 만든 버전. "
                + "출처가 빠지거나 더해지거나 다시 생성되거나 규칙이 바뀌면 바뀐다. 리포트가 없으면 null",
                example = "3f9a1c0d7b2e4a65", nullable = true)
        String sourceVersion,
        @Schema(description = "출처에 적용한 열람 범위. ACTIVE_MEMBER = 활성 회원이 리포트 상세로 볼 수 있는 완료 리포트",
                example = "ACTIVE_MEMBER")
        String accessScope,
        @Schema(description = "다시 만들거나 처음 만드는 중이라 아직 반영되지 않은 같은 단지 리포트 수. 완료되면 다음 조회에 들어온다",
                example = "0")
        int refreshingSourceCount
) {

    public static final String ACCESS_SCOPE_ACTIVE_MEMBER = "ACTIVE_MEMBER";

    @Schema(description = "출처 방문 리포트")
    public record Visit(
            @Schema(description = "리포트 ID", example = "48")
            Long reportId,
            @Schema(description = "방문일", example = "2026-10-20")
            LocalDate visitedOn,
            @Schema(description = "리포트 제목")
            String title,
            @Schema(description = "리포트 요약")
            String summary,
            @Schema(description = "출처 리포트 생성 완료 시각(출처 버전)")
            OffsetDateTime completedAt
    ) {
    }

    @Schema(description = "분야별 누적 의견")
    public record Category(
            @Schema(description = "분야 이름", example = "주차·차량")
            String category,
            @Schema(description = "REPEATED_CAUTION(주의 반복), REPEATED_POSITIVE(좋다는 의견 반복), "
                    + "CONFLICTING(좋다는 의견과 주의 의견이 함께), NEW_IN_LATEST(최근 방문에서 처음 나옴)")
            List<String> signals,
            @Schema(description = "직전 방문과 비교한 최근 변화. IMPROVED, WORSENED 또는 null", nullable = true)
            String recentChange,
            @Schema(description = "규칙으로 만든 한 줄 안내. 안내할 내용이 없으면 null", nullable = true)
            String note,
            @Schema(description = "방문별 의견(최근 방문순)")
            List<Entry> entries
    ) {
    }

    @Schema(description = "한 방문 리포트의 분야 의견")
    public record Entry(
            @Schema(description = "출처 리포트 ID", example = "48")
            Long reportId,
            @Schema(description = "방문일", example = "2026-10-20")
            LocalDate visitedOn,
            @Schema(description = "그 리포트의 분야 요약")
            String summary,
            @Schema(description = "좋다는 의견 수", example = "1")
            int positiveOpinionCount,
            @Schema(description = "주의 의견 수", example = "2")
            int cautionOpinionCount
    ) {
    }
}
