package com.ssafy.ssabangpalbang.business.dto.response;

import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import java.time.OffsetDateTime;

public record BusinessResponse(
        Long businessId, BusinessDetails details, Long version, BusinessStatus status, boolean displayEligible,
        Long createdByAdminId, Long updatedByAdminId, boolean legacyActorHistory,
        OffsetDateTime createdAt, OffsetDateTime updatedAt
) {
}
