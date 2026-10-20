package com.ssafy.ssabangpalbang.business.dto.response;

import com.ssafy.ssabangpalbang.business.domain.BusinessApplicationStatus;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;

import java.time.OffsetDateTime;

public record BusinessDraftResponse(
        Long businessId,
        Long applicationId,
        BusinessType businessType,
        BusinessApplicationStatus applicationStatus,
        int applicationVersion,
        OffsetDateTime createdAt
) {
}
