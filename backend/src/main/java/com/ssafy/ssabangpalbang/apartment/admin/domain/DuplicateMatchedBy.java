package com.ssafy.ssabangpalbang.apartment.admin.domain;

/** 기존 단지 후보를 찾은 키(159 매칭 키 재사용). 한 후보가 여러 키로 맞으면 앞의 것을 쓴다. */
public enum DuplicateMatchedBy {

    /** 같은 시군구, 도로명 키({@code 도로명|본번|부번}) 일치. */
    ROAD_ADDRESS,
    /** 같은 법정동, 정규화 단지명 키 일치. */
    NAME,
    /** 같은 법정동, 정규화 단지명 포함 관계(양쪽 2자 이상). */
    NAME_PARTIAL
}
