package com.ssafy.ssabangpalbang.apartmentreview.dto.request;

import com.ssafy.ssabangpalbang.apartmentreview.domain.ApartmentReviewExperienceType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** 별점은 1~5점 0.5 단위(단위 검사는 서비스), 본문은 선택·최대 500자(PM-025 #6). */
public record ApartmentReviewUpsertRequest(
        @NotNull @DecimalMin("1.0") @DecimalMax("5.0") BigDecimal rating,
        @Size(max = 500) String content,
        @NotNull ApartmentReviewExperienceType experienceType
) {
}
