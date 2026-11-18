package com.ssafy.ssabangpalbang.moderation.dto.response;

/** 차단·해제 뒤 대상 회원과의 차단 상태. 프로필 응답의 isBlocked와 같은 의미다. */
public record MemberBlockResponse(
        Long memberId,
        boolean isBlocked
) {
}
