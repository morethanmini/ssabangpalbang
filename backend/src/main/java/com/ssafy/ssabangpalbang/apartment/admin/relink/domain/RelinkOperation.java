package com.ssafy.ssabangpalbang.apartment.admin.relink.domain;

/**
 * 재연결 작업 종류({@code transaction_relink_history.operation}, V72 CHECK와 같다, S15P31F104-226).
 * 요청 {@code target.type}은 앞의 넷이고, {@link #NAME_PARTIAL_CONVERSION}은 배포 시 전환 전용 API로만 만든다.
 */
public enum RelinkOperation {

    /** 수동 규칙 저장(aptSeq·동 → 아파트) 후 범위 안 저장 거래 재판정. */
    RULE_APPLY,
    /** 살아 있는 규칙을 다른 아파트로 바꿈(옛 규칙 소프트 삭제 + 새 규칙) 후 재판정. */
    RULE_UPDATE,
    /** 규칙 해제(D2 삭제 서비스: 붙어 있던 거래를 떼어내 PENDING 결손) 후 재판정. */
    RULE_RELEASE,
    /** 규칙을 바꾸지 않고 현재 규칙·매처로 재판정. */
    REMATCH,
    /** 배포 시 전환: {@code match_method='NAME_PARTIAL'} 저장 거래 전체를 재판정해 {@code REVIEW_REQUIRED} 결손으로 옮긴다. */
    NAME_PARTIAL_CONVERSION;

    public boolean changesRule() {
        return this == RULE_APPLY || this == RULE_UPDATE || this == RULE_RELEASE;
    }
}
