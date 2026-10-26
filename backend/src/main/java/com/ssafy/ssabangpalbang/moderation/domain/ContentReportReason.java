package com.ssafy.ssabangpalbang.moderation.domain;

/** 신고 사유. BE-019 원문 7종(docs/requirements/PM-010.md). */
public enum ContentReportReason {
    ABUSE,
    SPAM,
    SEXUAL_ILLEGAL,
    IMPERSONATION,
    PRIVACY,
    MISINFORMATION,
    OTHER
}
