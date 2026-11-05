package com.ssafy.ssabangpalbang.residenceevidence.domain;

/** residence_evidence_file.status(V88 CHECK와 같은 값). */
public enum ResidenceEvidenceStatus {
    /** 업로드 URL만 발급했고 아직 확인하지 않았다. */
    PENDING,
    /** 게이트웨이 verify로 최종 키를 받았다. 지정 관리자가 열람할 수 있다. */
    STORED,
    /** 저장소 원본(업로드 키·최종 키)을 지웠다. 메타데이터 행만 남는다. */
    DESTROYED
}
