package com.ssafy.ssabangpalbang.report.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Schema(description = "MENTOR-02 공개 리포트 TOP10. 광고·제휴 노출과 섞지 않는다")
public record ReportRankingResponse(
        @Schema(description = "요청한 시도 코드(2자리). 전체면 null") String cityCode,
        @Schema(description = "요청한 시군구 코드(5자리). 없으면 null") String districtCode,
        @Schema(description = "랭킹에 들어가는 최소 평가 수") int minRatingCount,
        @Schema(description = "기준을 넘는 리포트가 없어 순위를 만들지 않았다(\"충분한 평가 없음\")") boolean insufficient,
        List<Item> items
) {

    public record Item(
            int rank,
            @Schema(description = "공개 버전 ID. 공개본 조회 경로에 쓴다") Long publicationId,
            Long reportId,
            String title,
            Long apartmentId,
            String apartmentName,
            String districtCode,
            String districtName,
            @Schema(description = "임장 날짜(KST)") LocalDate visitedOn,
            OffsetDateTime publishedAt,
            @Schema(description = "평균 별점(소수 첫째 자리)") BigDecimal averageScore,
            int ratingCount
    ) {
    }
}
