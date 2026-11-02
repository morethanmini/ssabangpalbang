package com.ssafy.ssabangpalbang.review.domain;

/**
 * 스터디원 평가 공개 상태(V98). HIDDEN은 목록·요약·새 신고 대상에서 빠지지만
 * 중복 작성 검사와 내가 평가한 대상 계산에는 남는다.
 * 값을 바꾸는 운영 조치는 BE-022·BE-027이 붙인다.
 */
public enum MemberReviewStatus {
    PUBLISHED,
    HIDDEN
}
