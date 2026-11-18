package com.ssafy.ssabangpalbang.apartment.admin.domain;

/** {@code apartment.source}(V69). */
public enum ApartmentSource {

    /** K-apt 동기화 단지. {@code complex_code} = kaptCode. 동기화가 값을 덮으므로 관리자 API로 수정하지 않는다. */
    KAPT,
    /** 관리자 수동 등록 단지. {@code complex_code} = {@code MANUAL-{UUID v4}}. 동기화가 건드리지 않는다. */
    MANUAL;

    public static final String MANUAL_CODE_PREFIX = "MANUAL-";
}
