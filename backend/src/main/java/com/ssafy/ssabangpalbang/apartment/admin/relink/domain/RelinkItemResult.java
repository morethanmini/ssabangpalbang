package com.ssafy.ssabangpalbang.apartment.admin.relink.domain;

/** 재연결이 판정한 저장 거래 1건의 결과({@code transaction_relink_item.result}, S15P31F104-226). */
public enum RelinkItemResult {

    /** 다른 아파트로 옮겼다. */
    RELINKED,
    /** 매칭에 실패해 행을 삭제하고 PENDING 결손으로 남겼다(D2와 같다). */
    DETACHED,
    /** 아파트가 그대로다(매칭 방식·매처 버전만 바뀌었을 수 있다). */
    UNCHANGED,
    /** 규칙이 없어 자동 매칭 단계가 필요한데 원문이 없어 재판정하지 못했다. 바꾸지 않았다. */
    SKIPPED_NO_SOURCE
}
