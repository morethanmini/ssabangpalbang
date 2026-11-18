package com.ssafy.ssabangpalbang.apartmentreview.dto.response;

import com.ssafy.ssabangpalbang.apartmentreview.domain.ApartmentReviewExperienceType;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceCertificationBadge;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationBadge;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 공개 리뷰 목록(최신순). nextCursor는 마지막 항목의 reviewId다. */
public record ApartmentReviewListResponse(
        List<Item> content,
        Long nextCursor,
        boolean hasNext
) {

    public record Item(
            long reviewId,
            BigDecimal rating,
            String content,
            ApartmentReviewExperienceType experienceType,
            boolean edited,
            Instant createdAt,
            Author author,
            boolean mine,
            VisitCertificationBadge visitCertification,
            ResidenceCertificationBadge residenceCertification
    ) {
    }

    /** 탈퇴한 작성자는 memberId가 null이고 닉네임이 "탈퇴한 회원"이다. */
    public record Author(
            Long memberId,
            String nickname,
            String profileImageUrl,
            String selectedCharacterId
    ) {
    }
}
