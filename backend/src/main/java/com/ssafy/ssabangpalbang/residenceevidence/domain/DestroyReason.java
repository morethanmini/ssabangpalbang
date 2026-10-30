package com.ssafy.ssabangpalbang.residenceevidence.domain;

/** residence_evidence_file.destroy_reason(V88 CHECK와 같은 값). */
public enum DestroyReason {
    /** 업로드 예약 뒤 확인되지 않음(업로드 만료 +24시간). */
    UPLOAD_ABANDONED,
    /** 승인·반려 확정 +30일(PM-010 #3). */
    RETENTION_EXPIRED,
    /** 신청 취소. */
    CANCELED,
    /** 탈퇴 유예가 끝나 회원 파기 작업에서 함께 파기(PM-010:39). */
    MEMBER_PURGED
}
