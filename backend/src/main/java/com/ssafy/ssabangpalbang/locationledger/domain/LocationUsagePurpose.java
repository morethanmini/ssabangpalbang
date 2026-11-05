package com.ssafy.ssabangpalbang.locationledger.domain;

/** 위치를 처리한 목적. 값을 바꾸면 V101 CHECK도 새 마이그레이션으로 바꾼다. */
public enum LocationUsagePurpose {
    FIELD_VISIT_START_CHECK,
    HOME_WEATHER,
    APARTMENT_NEARBY_SEARCH,
    CHATBOT_LOCATION
}
