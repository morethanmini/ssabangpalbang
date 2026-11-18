package com.ssafy.ssabangpalbang.locationledger.domain;

/** 처리 유형. PROVIDE(제3자 제공)와 recipient는 144 결과를 위해 스키마에만 두고 지금은 USE만 쓴다(Q3c). */
public enum LocationProcessingType {
    USE,
    PROVIDE
}
