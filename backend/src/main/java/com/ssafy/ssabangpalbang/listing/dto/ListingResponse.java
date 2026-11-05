package com.ssafy.ssabangpalbang.listing.dto;

import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import java.time.Instant;
import java.util.List;

public record ListingResponse(Long listingId,Long officeId,Long businessId,String sourceReference,ListingDetails details,
        ListingStatus status,Long version,Long detailsRevision,Long approvedDetailsRevision,ApartmentIdentity apartment,
        Long businessVersion,Long officeVersion,Long createdByAdminId,Long updatedByAdminId,Instant createdAt,Instant updatedAt,
        Readiness readiness,String priceType,boolean externalDisplayEnabled,boolean inquiryEnabled,
        ListingLifecycle lifecycle,String effectiveState,Instant deletedAt) {
    public record Readiness(boolean candidateEligible,List<String> blockers) {public Readiness {blockers=List.copyOf(blockers);}}
    public record Page<T>(List<T> items,int page,int size,long totalElements,boolean hasNext) {}
    public record Audit(Long auditId,Long actorAdminId,String action,ListingStatus fromStatus,ListingStatus toStatus,Long listingVersion,
            Long detailsRevision,ListingSnapshot snapshot,ListingRequests.Review review,String reason,Instant createdAt) {}
    public record Revision(Long listingId,Long detailsRevision,ListingDetails details,ApartmentIdentity apartment,Long actorAdminId,Instant createdAt) {}
}
