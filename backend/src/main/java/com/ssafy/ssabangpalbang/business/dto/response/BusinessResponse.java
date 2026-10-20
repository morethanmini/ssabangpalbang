package com.ssafy.ssabangpalbang.business.dto.response;

import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import java.time.OffsetDateTime;

public record BusinessResponse(
        Long businessId, BusinessDetails details, Long version,
        Long createdByMemberId, Long updatedByMemberId,
        OffsetDateTime createdAt, OffsetDateTime updatedAt
) {
}
