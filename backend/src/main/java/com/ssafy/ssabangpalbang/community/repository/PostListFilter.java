package com.ssafy.ssabangpalbang.community.repository;

/**
 * 게시글 목록에 덧붙는 필터(MENTOR-06).
 * regionPrefix는 단지 시군구 코드의 앞부분(시도 2자리 또는 시군구 5자리),
 * recruitingOnly는 모집 게시판에서 지금 신청받는 스터디의 글만 볼지.
 */
public record PostListFilter(
        String regionPrefix,
        Long apartmentId,
        boolean recruitingOnly
) {

    public static final PostListFilter NONE =
            new PostListFilter(null, null, false);
}
