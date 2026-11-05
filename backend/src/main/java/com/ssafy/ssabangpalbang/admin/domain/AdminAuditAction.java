package com.ssafy.ssabangpalbang.admin.domain;

public enum AdminAuditAction {
    LOGIN_SUCCEEDED,
    LOGIN_FAILED,
    LOGIN_LOCKED,
    LOGOUT,
    /** 신고 대상 상세(신고 설명·신고 당시 스냅샷) 열람. BE-021 */
    REPORT_TARGET_VIEWED,
    /** 회원·단지 스터디 임장 인증 근거(참여 세션·시각) 열람. BE-073 */
    VISIT_CERTIFICATION_VIEWED,
    /** 스터디 임장 인증 인정·회수·해제. BE-073 */
    VISIT_CERTIFICATION_OVERRIDDEN
}
