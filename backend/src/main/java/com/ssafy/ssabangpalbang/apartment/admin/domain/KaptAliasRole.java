package com.ssafy.ssabangpalbang.apartment.admin.domain;

/** {@code apartment_kapt_alias.role}(V70, S15P31F104-238). */
public enum KaptAliasRole {

    /** 대표 아파트 자신의 단지코드({@code apartment.complex_code}와 같다). 아파트당 1개. */
    PRIMARY,
    /** 병합으로 흡수한 단지코드. 그 단지코드의 {@code apartment} 행은 병합 때 지워졌다. */
    ABSORBED
}
