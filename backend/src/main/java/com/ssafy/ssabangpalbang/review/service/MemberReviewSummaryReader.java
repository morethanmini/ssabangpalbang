package com.ssafy.ssabangpalbang.review.service;

import com.ssafy.ssabangpalbang.review.domain.MemberReviewStatus;
import com.ssafy.ssabangpalbang.review.dto.response.MemberReviewSummaryResponse;
import com.ssafy.ssabangpalbang.review.repository.MemberReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 피평가자의 평가 요약(topTags, 받은 좋아요 수, 평가 수)을 조립한다.
 * 평가 목록 조회와 회원 프로필(내/공개)에서 공통으로 사용한다.
 *
 * <p>공개(PUBLISHED) 평가만 센다. 요약을 저장하지 않고 요청마다 세므로
 * 숨김·복구가 다음 조회부터 바로 반영된다.
 */
@Component
@RequiredArgsConstructor
public class MemberReviewSummaryReader {

    private final MemberReviewRepository memberReviewRepository;

    public MemberReviewSummaryResponse read(Long revieweeId) {
        return MemberReviewSummaryResponse.of(
                memberReviewRepository.countByRevieweeIdAndStatus(
                        revieweeId,
                        MemberReviewStatus.PUBLISHED
                ),
                memberReviewRepository.countByRevieweeIdAndStatusAndLikedTrue(
                        revieweeId,
                        MemberReviewStatus.PUBLISHED
                ),
                memberReviewRepository.aggregateTagCountsByRevieweeIdAndStatus(
                        revieweeId,
                        MemberReviewStatus.PUBLISHED
                )
        );
    }
}
