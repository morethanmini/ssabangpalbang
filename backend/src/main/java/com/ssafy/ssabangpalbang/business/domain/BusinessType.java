package com.ssafy.ssabangpalbang.business.domain;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum BusinessType {
    DEVELOPER_ADVERTISER,
    MOVING_PARTNER,
    INTERIOR_PARTNER,
    REAL_ESTATE_BROKER;

    @JsonCreator
    public static BusinessType fromJson(String value) {
        return value == null ? null : valueOf(value);
    }
}
