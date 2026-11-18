package com.ssafy.ssabangpalbang.locationledger.dto.response;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentState;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationProcessingType;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Duration;
import java.time.OffsetDateTime;

/** 본인 열람 항목. 좌표·거리·해시 필드는 원장에도 응답에도 없다. */
public record LocationUsageItem(
        long recordId,
        OffsetDateTime occurredAt,
        LocationUsagePurpose purpose,
        LocationProcessingType processingType,
        String recipient,
        LocationUsageOutcome outcome,
        Long studyId,
        LocationConsentState consentState,
        String consentVersion,
        @Schema(description = "현재 보존 기간 설정 기준 파기 예정 시각(occurredAt + retention-days). 설정이 바뀌면 달라진다")
        OffsetDateTime expiresAt
) {

    public static LocationUsageItem from(LocationUsageRecord record, int retentionDays) {
        return new LocationUsageItem(
                record.getId(),
                LocationLedgerTime.toSeoul(record.getOccurredAt()),
                record.getPurpose(),
                record.getProcessingType(),
                record.getRecipient(),
                record.getOutcome(),
                record.getStudyId(),
                record.getConsentState(),
                record.getConsentVersion(),
                LocationLedgerTime.toSeoul(record.getOccurredAt().plus(Duration.ofDays(retentionDays)))
        );
    }
}
