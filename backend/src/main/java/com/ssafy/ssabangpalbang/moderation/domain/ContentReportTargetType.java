package com.ssafy.ssabangpalbang.moderation.domain;

/** 신고 대상. 아파트 리뷰는 BE-072(apartment_review)가 생기면 추가한다. */
public enum ContentReportTargetType {
    POST,
    COMMENT,
    CHAT_MESSAGE,
    MEMBER_REVIEW,
    AI_REPORT,
    CHATBOT_ANSWER
}
