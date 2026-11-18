package com.ssafy.ssabangpalbang.advertising.dto.response;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import java.time.OffsetDateTime;

public record CampaignResponse(Long campaignId,Long businessId,CampaignDetails details,Integer revision,
        Integer approvedRevision,Long version,CampaignStatus status,CampaignEligibility eligibility,
        boolean externalDisplayEnabled,Long createdByAdminId,Long updatedByAdminId, boolean legacyActorHistory,
        OffsetDateTime createdAt,OffsetDateTime updatedAt) {}
