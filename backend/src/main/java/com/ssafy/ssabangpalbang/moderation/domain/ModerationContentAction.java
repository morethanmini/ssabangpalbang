package com.ssafy.ssabangpalbang.moderation.domain;

/**
 * 판정과 함께 하는 콘텐츠 조치(BE-022). 대상마다 허용 조치가 다르다: 글은 숨김·삭제·복구, 댓글·채팅은 삭제,
 * 아파트 리뷰·스터디원 평가는 숨김·복구, 나머지는 없음만. 복구는 숨김만 되돌린다(삭제는 되돌리지 않는다).
 */
public enum ModerationContentAction {
    NONE,
    HIDE,
    DELETE,
    RESTORE
}
