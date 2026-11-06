package com.ssafy.ssabangpalbang.locationledger.domain;

/** 처리 결과. 거리 값은 남기지 않고 결과 코드로만 남긴다. */
public enum LocationUsageOutcome {
    WITHIN_RANGE,
    OUT_OF_RANGE,
    ALREADY_STARTED,
    USED,
    RECEIVED_UNUSED
}
