package com.ssafy.ssabangpalbang.residenceevidence.domain;

/** residence_evidence_access_log.action(V88 CHECK와 같은 값). */
public enum ResidenceEvidenceAccessAction {
    /** 지정 관리자에게 열람 URL을 발급했다. */
    EVIDENCE_VIEWED,
    /** REVIEW 권한은 있지만 지정 관리자가 아니라 거부했다. */
    EVIDENCE_VIEW_DENIED
}
