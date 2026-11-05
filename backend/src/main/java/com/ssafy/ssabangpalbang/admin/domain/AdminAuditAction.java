package com.ssafy.ssabangpalbang.admin.domain;

public enum AdminAuditAction {
    LOGIN_SUCCEEDED,
    LOGIN_FAILED,
    LOGIN_LOCKED,
    LOGOUT,
    /** 신고 대상 상세(신고 설명·신고 당시 스냅샷) 열람. BE-021 */
    REPORT_TARGET_VIEWED,
    /** 지정 관리자가 회원의 위치정보 이용 기록 원장을 열람. BE-032 */
    LOCATION_LEDGER_VIEWED,
    /** REVIEW 권한은 있으나 지정 목록 밖인 관리자의 원장 열람 거부. BE-032 */
    LOCATION_LEDGER_VIEW_DENIED
}
