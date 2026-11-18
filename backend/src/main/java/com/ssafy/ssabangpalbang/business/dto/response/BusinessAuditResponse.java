package com.ssafy.ssabangpalbang.business.dto.response;

import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;

import java.time.OffsetDateTime;

public record BusinessAuditResponse(Long auditId, Long actorAdminId, String action, BusinessStatus fromStatus,
                                    BusinessStatus toStatus, Long businessVersion, String reason,
                                    OffsetDateTime createdAt) {
}
