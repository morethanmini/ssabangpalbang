package com.ssafy.ssabangpalbang.fieldvisit.domain;

/** BE-076 사진 초안 상태. 사용자 검토·적용 상태이며 AI 처리 상태({@link FieldPhotoDraftAnalysisState})와 따로 둔다. */
public enum FieldPhotoDraftStatus {
    ANALYZING,
    READY,
    APPLIED,
    CANCELED
}
