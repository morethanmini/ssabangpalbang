package com.ssafy.ssabangpalbang.partner.dto;

import com.ssafy.ssabangpalbang.partner.domain.PartnerStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PartnerProfileResponse(Long partnerId,Long businessId,PartnerDetails details,PartnerStatus status,Long version,
        Long approvedBusinessVersion,Instant approvedAt,Long createdByAdminId,Long updatedByAdminId,Instant createdAt,Instant updatedAt,
        Readiness readiness,ReviewSummary reviewSummary,boolean quoteGuaranteed,boolean externalDisplayEnabled,boolean inquiryEnabled) {
    public record Readiness(boolean candidateEligible,List<String> blockers) {public Readiness {blockers=List.copyOf(blockers);}}
    public record ReviewSummary(String status,long count,BigDecimal averageRating) {}
    public record Page<T>(List<T> items,int page,int size,long totalElements,boolean hasNext) {}
    public record Audit(Long auditId,Long actorAdminId,String action,PartnerStatus fromStatus,PartnerStatus toStatus,
            Long partnerVersion,PartnerDetails details,PartnerRequests.Review review,String reason,Instant createdAt) {}
}
