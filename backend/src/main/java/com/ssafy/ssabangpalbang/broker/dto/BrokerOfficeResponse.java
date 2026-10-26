package com.ssafy.ssabangpalbang.broker.dto;

import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import java.time.Instant;
import java.util.List;

public record BrokerOfficeResponse(Long officeId, Long businessId, BrokerDetails details, BrokerStatus status,
        Long version, BrokerRequests.Review verification, Long createdByAdminId, Long updatedByAdminId,
        Instant createdAt, Instant updatedAt, Readiness readiness, boolean externalDisplayEnabled) {
    public record Readiness(boolean listingReady, List<String> blockers) {public Readiness {blockers=List.copyOf(blockers);}}
    public record Page<T>(List<T> items, int page, int size, long totalElements, boolean hasNext) {}
    public record Audit(Long auditId, Long actorAdminId, String action, BrokerStatus fromStatus, BrokerStatus toStatus,
            Long officeVersion, BrokerDetails details, BrokerRequests.Review review, String reason, Instant createdAt) {}
}
