package com.ssafy.ssabangpalbang.locationledger.dto.response;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** 응답 시각은 Asia/Seoul offset으로 내보낸다. */
final class LocationLedgerTime {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private LocationLedgerTime() {
    }

    static OffsetDateTime toSeoul(Instant instant) {
        return instant == null ? null : instant.atZone(SEOUL).toOffsetDateTime();
    }
}
