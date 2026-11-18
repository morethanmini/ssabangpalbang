package com.ssafy.ssabangpalbang.locationledger.domain;

/** 원장 행을 쓴 시점의 위치 동의 상태 스냅샷. 동의 이벤트가 없으면 NONE이다. */
public enum LocationConsentState {
    AGREED,
    WITHDRAWN,
    NONE
}
