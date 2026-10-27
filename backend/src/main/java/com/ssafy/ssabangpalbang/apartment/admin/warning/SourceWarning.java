package com.ssafy.ssabangpalbang.apartment.admin.warning;

/**
 * 실거래 원문 ↔ 아파트 차이 경고(S15P31F104-226 검수 조회, 207 결손 후보 비교 공용). 확인이 필요하다는 표시일 뿐 오매칭 확정이 아니다.
 * 건수를 "오매칭 N건"처럼 집계하지 않는다.
 */
public enum SourceWarning {

    /** 원문 도로명이 아파트 주소(흡수 별칭 포함)의 도로명 키와 다르거나, 원문 법정동이 아파트 법정동과 다르다. */
    ADDRESS_MISMATCH,
    /** 원문 건축연도와 아파트 준공연도가 3년 이상 차이 난다. */
    BUILD_YEAR_GAP,
    /** 원문 도로명 키에 후보 아파트가 2개 이상이다. */
    MULTIPLE_ROAD_CANDIDATES
}
