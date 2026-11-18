package com.ssafy.ssabangpalbang.locationledger.dto.response;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentState;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationProcessingType;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;

import java.time.OffsetDateTime;

/** 지정 관리자 열람 항목. 본인 열람 항목에 memberId만 더한다. */
public record AdminLocationUsageItem(
        long memberId,
        long recordId,
        OffsetDateTime occurredAt,
        LocationUsagePurpose purpose,
        LocationProcessingType processingType,
        String recipient,
        LocationUsageOutcome outcome,
        Long studyId,
        LocationConsentState consentState,
        String consentVersion,
        OffsetDateTime expiresAt
) {

    public static AdminLocationUsageItem from(LocationUsageRecord record, int retentionDays) {
        LocationUsageItem item = LocationUsageItem.from(record, retentionDays);
        return new AdminLocationUsageItem(
                record.getMemberId(),
                item.recordId(),
                item.occurredAt(),
                item.purpose(),
                item.processingType(),
                item.recipient(),
                item.outcome(),
                item.studyId(),
                item.consentState(),
                item.consentVersion(),
                item.expiresAt()
        );
    }
}
