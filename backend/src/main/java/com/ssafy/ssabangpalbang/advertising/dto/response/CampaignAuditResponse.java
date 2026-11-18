package com.ssafy.ssabangpalbang.advertising.dto.response;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignReviewRequest;
import java.time.OffsetDateTime;
public record CampaignAuditResponse(Long auditId,Long actorAdminId,String action,CampaignStatus fromStatus,CampaignStatus toStatus,
        Integer revision,Long campaignVersion,CampaignReviewRequest.Decision decision,String reason,OffsetDateTime createdAt) {}
