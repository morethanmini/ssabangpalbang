package com.ssafy.ssabangpalbang.locationledger.dto.response;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentEvent;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentSnapshot;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentState;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

public record LocationConsentResponse(
        @Schema(description = "현재 동의 상태. 이력이 없으면 NONE", example = "AGREED")
        LocationConsentState state,
        @Schema(description = "가장 최근 동의·철회의 고지 버전. NONE이면 null", example = "gps-location-v1")
        String noticeVersion,
        @Schema(description = "가장 최근 동의·철회 시각(Asia/Seoul). NONE이면 null")
        OffsetDateTime decidedAt
) {

    public static LocationConsentResponse from(LocationConsentEvent latest) {
        if (latest == null) {
            return new LocationConsentResponse(LocationConsentState.NONE, null, null);
        }
        return new LocationConsentResponse(
                LocationConsentSnapshot.of(latest).state(),
                latest.getNoticeVersion(),
                LocationLedgerTime.toSeoul(latest.getOccurredAt())
        );
    }
}
