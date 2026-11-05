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
    MESSAGE,
    /** 분양 광고 캠페인(BE-043). targetId는 presale_campaign.id다. */
    PRESALE_CAMPAIGN,
    /** 이사·인테리어 제휴 업체(BE-043). targetId는 partner_profile.id다. */
    PARTNER_PROFILE,
    /** 중개 매물(BE-043). targetId는 property_listing.id다. */
    PROPERTY_LISTING
}
