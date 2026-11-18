package com.ssafy.ssabangpalbang.review.repository;

import com.ssafy.ssabangpalbang.review.domain.MemberReview;
import com.ssafy.ssabangpalbang.review.domain.MemberReviewStatus;
import com.ssafy.ssabangpalbang.review.repository.projection.MemberReviewTagCountRow;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * 스터디원 평가 조회.
 *
 * <p>목록·요약 쿼리는 상태 인자를 받는다(호출처는 PUBLISHED만 넘긴다). 중복 작성 검사와
 * 내가 평가한 대상 조회는 숨긴 평가도 세어 숨긴 뒤 같은 대상에게 다시 쓰지 못하게 한다.
 */
public interface MemberReviewRepository
        extends JpaRepository<MemberReview, Long> {

    boolean existsByStudyIdAndReviewerIdAndRevieweeId(
            Long studyId,
            Long reviewerId,
            Long revieweeId
    );

    @Query("""
            SELECT review.revieweeId
            FROM MemberReview review
            WHERE review.studyId = :studyId
              AND review.reviewerId = :reviewerId
            """)
    List<Long> findRevieweeIdsByStudyIdAndReviewerId(
            @Param("studyId") Long studyId,
            @Param("reviewerId") Long reviewerId
    );

    long countByRevieweeIdAndStatus(
            Long revieweeId,
            MemberReviewStatus status
    );

    long countByRevieweeIdAndStatusAndLikedTrue(
            Long revieweeId,
            MemberReviewStatus status
    );

    /**
     * 피평가자가 받은 평가 중 주어진 상태의 태그를 tag_code별로 집계한다.
     * count 내림차순, 동점이면 tag_code 오름차순으로 안정 정렬한다.
     */
    @Query("""
            SELECT tag.tagCode AS tagCode,
                   COUNT(tag.id) AS tagCount
            FROM MemberReviewTag tag, MemberReview review
            WHERE review.id = tag.reviewId
              AND review.revieweeId = :revieweeId
              AND review.status = :status
            GROUP BY tag.tagCode
            ORDER BY COUNT(tag.id) DESC, tag.tagCode ASC
            """)
    List<MemberReviewTagCountRow> aggregateTagCountsByRevieweeIdAndStatus(
            @Param("revieweeId") Long revieweeId,
            @Param("status") MemberReviewStatus status
    );

    @Query("""
            SELECT review
            FROM MemberReview review
            WHERE review.revieweeId = :revieweeId
              AND review.status = :status
            ORDER BY review.createdAt DESC, review.id DESC
            """)
    List<MemberReview> findFirstPageByRevieweeIdAndStatus(
            @Param("revieweeId") Long revieweeId,
            @Param("status") MemberReviewStatus status,
            Pageable pageable
    );

    @Query("""
            SELECT review
            FROM MemberReview review
            WHERE review.revieweeId = :revieweeId
              AND review.status = :status
              AND (
                  review.createdAt < :createdAt
                  OR (
                      review.createdAt = :createdAt
                      AND review.id < :reviewId
                  )
              )
            ORDER BY review.createdAt DESC, review.id DESC
            """)
    List<MemberReview> findNextPageByRevieweeIdAndStatus(
            @Param("revieweeId") Long revieweeId,
            @Param("status") MemberReviewStatus status,
            @Param("createdAt") Instant createdAt,
            @Param("reviewId") Long reviewId,
            Pageable pageable
    );
}
