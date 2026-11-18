package com.ssafy.ssabangpalbang.visitreview.certification;

/**
 * 관리자 보정 동작(PM-025 #8). 계산값을 덮는 예외 행으로만 저장한다.
 * {@link #CLEAR}는 이전 보정을 끄고 계산값(실제 임장 참여)으로 되돌린다.
 */
public enum VisitCertificationAction {
    GRANT,
    REVOKE,
    CLEAR
}
