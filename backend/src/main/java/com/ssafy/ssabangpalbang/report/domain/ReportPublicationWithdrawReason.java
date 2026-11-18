package com.ssafy.ssabangpalbang.report.domain;

/** report_publication.withdraw_reason 값이다(V80, PM-001 D3). */
public enum ReportPublicationWithdrawReason {
    /** 스터디장이 공개본 전체를 철회 */
    LEADER,
    /** 기록 작성자가 공개 동의를 철회 */
    CONSENT_REVOKED,
    /** 공개본에 들어간 사진의 작성자가 사본 승인을 철회 */
    PHOTO_REVOKED
}
