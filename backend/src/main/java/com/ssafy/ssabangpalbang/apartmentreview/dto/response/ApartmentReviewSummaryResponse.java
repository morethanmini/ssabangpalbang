package com.ssafy.ssabangpalbang.apartmentreview.dto.response;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 공개 리뷰 집계. 인증 여부와 관계없이 공개 리뷰를 모두 센다(PM-025). averageRating은 리뷰가 없으면 null.
 * ratingCounts는 "1"~"5" 키를 항상 담고, 0.5점은 내림해 센다(4.5점은 "4").
 */
public record ApartmentReviewSummaryResponse(
        long reviewCount,
        BigDecimal averageRating,
        Map<String, Long> ratingCounts
) {
}
