package com.ssafy.ssabangpalbang.moderation.domain;

/** 신고 처리 상태. 판정(IN_REVIEW 이후)은 BE-022 관리자 기능이 바꾼다. */
public enum ContentReportStatus {
    RECEIVED,
    IN_REVIEW,
    ACTIONED,
    DISMISSED
}
