package com.ssafy.ssabangpalbang.apartmentreview.dto.response;

import com.ssafy.ssabangpalbang.apartmentreview.domain.ApartmentReviewExperienceType;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceCertificationBadge;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationBadge;

import java.math.BigDecimal;
import java.time.Instant;

/** 내 리뷰. status는 PUBLISHED 또는 HIDDEN(관리자가 숨김)이다. */
public record ApartmentReviewMyResponse(
        long reviewId,
        long apartmentId,
        BigDecimal rating,
        String content,
        ApartmentReviewExperienceType experienceType,
        String status,
        boolean edited,
        Instant createdAt,
        VisitCertificationBadge visitCertification,
        ResidenceCertificationBadge residenceCertification
) {
}
