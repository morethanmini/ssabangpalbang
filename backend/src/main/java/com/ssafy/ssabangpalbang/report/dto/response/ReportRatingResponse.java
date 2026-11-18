package com.ssafy.ssabangpalbang.report.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "MENTOR-02 공개 리포트 별점 요약")
public record ReportRatingResponse(
        @Schema(description = "평균 별점(소수 첫째 자리). 평가가 없으면 null") BigDecimal averageScore,
        int ratingCount,
        @Schema(description = "내가 남긴 별점. 없으면 null") Integer myScore,
        @Schema(description = "별점을 남길 수 있는가. 그 스터디의 스터디장·스터디원·임장 참여자는 false") boolean canRate
) {
}
