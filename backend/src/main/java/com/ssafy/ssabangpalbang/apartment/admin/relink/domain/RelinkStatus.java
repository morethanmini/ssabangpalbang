package com.ssafy.ssabangpalbang.apartment.admin.relink.domain;

/**
 * 재연결 이력 상태({@code transaction_relink_history.status}, S15P31F104-226).
 * 규칙만 바뀌고 거래 갱신·결손 복구가 끝나지 않았으면 {@link #SUCCEEDED}가 될 수 없다(V72 CHECK).
 */
public enum RelinkStatus {

    /** 실행 중. 서버가 중간에 멈추면 남을 수 있고, 잠금을 잡은 재시도가 이어서 처리한다. */
    RUNNING,
    /** 규칙 변경·범위 안 거래 재판정·결손 복구를 모두 마쳤다. */
    SUCCEEDED,
    /** 일부 커밋 후 실패해 멈췄다. 재시도가 남은 범위를 이어서 맞춘다. */
    PARTIAL,
    /** 아무것도 커밋하지 못하고 실패했다. */
    FAILED
}
