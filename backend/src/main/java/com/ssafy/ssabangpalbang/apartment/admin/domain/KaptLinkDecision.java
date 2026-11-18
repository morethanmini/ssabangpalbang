package com.ssafy.ssabangpalbang.apartment.admin.domain;

/** {@code apartment_kapt_link_decision.decision}(V69). */
public enum KaptLinkDecision {

    /** 수동 단지의 {@code complex_code}를 kaptCode로 바꿔 K-apt 단지로 전환했다({@code apartment.id} 불변). */
    CONVERTED,
    /** 수동 단지와 별개 단지로 확정했다. 다음 동기화가 그 kaptCode를 새 행으로 저장한다. */
    DISTINCT
}
