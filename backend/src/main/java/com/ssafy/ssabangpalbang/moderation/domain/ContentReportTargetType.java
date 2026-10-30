package com.ssafy.ssabangpalbang.moderation.domain;

/** 신고 대상. */
public enum ContentReportTargetType {
    POST,
    COMMENT,
    CHAT_MESSAGE,
    MEMBER_REVIEW,
    AI_REPORT,
    CHATBOT_ANSWER,
    APARTMENT_REVIEW,
    /** 알림함에 저장된 1:1 쪽지(notification.type='MESSAGE'). targetId는 notificationId다. */
    MESSAGE
}
