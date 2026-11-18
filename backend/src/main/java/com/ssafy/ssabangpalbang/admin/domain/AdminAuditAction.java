package com.ssafy.ssabangpalbang.admin.domain;

public enum AdminAuditAction {
    LOGIN_SUCCEEDED,
    LOGIN_FAILED,
    LOGIN_LOCKED,
    LOGOUT,
    /** 신고 대상 상세(신고 설명·신고 당시 스냅샷) 열람. BE-021 */
    REPORT_TARGET_VIEWED
}
