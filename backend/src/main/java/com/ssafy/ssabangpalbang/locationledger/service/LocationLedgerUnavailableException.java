package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;

/**
 * 원장 행을 남기지 못했다. 호출한 쪽이 정책대로 처리한다: 임장 시작·주변 검색은 503으로 막고(fail-closed),
 * 홈은 좌표를 버리고, 챗봇은 무시한다. 메시지에는 목적 코드만 넣는다.
 */
public class LocationLedgerUnavailableException extends RuntimeException {

    private final LocationUsagePurpose purpose;

    public LocationLedgerUnavailableException(LocationUsagePurpose purpose, Throwable cause) {
        super("location usage ledger unavailable: purpose=" + purpose, cause);
        this.purpose = purpose;
    }

    public LocationUsagePurpose getPurpose() {
        return purpose;
    }
}
