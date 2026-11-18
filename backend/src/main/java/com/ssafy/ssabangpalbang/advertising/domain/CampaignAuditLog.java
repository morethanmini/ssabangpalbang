package com.ssafy.ssabangpalbang.advertising.domain;

import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignReviewRequest;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

@Getter @Entity @Table(name="presale_campaign_audit")
@NoArgsConstructor(access=AccessLevel.PROTECTED)
public class CampaignAuditLog {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="campaign_id",nullable=false,updatable=false) private Long campaignId;
    @Column(nullable=false,updatable=false) private Integer revision;
    @Column(name="campaign_version",nullable=false,updatable=false) private Long campaignVersion;
    @Column(name="actor_member_id",updatable=false) private Long actorMemberId;
    @Column(name="actor_admin_id",updatable=false) private Long actorAdminId;
    @Column(nullable=false,updatable=false,length=30) private String action;
    @Enumerated(EnumType.STRING) @Column(name="from_status",updatable=false,length=20) private CampaignStatus fromStatus;
    @Enumerated(EnumType.STRING) @Column(name="to_status",nullable=false,updatable=false,length=20) private CampaignStatus toStatus;
    @Column(nullable=false,updatable=false,length=500) private String reason;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="review_details",updatable=false,columnDefinition="jsonb") private CampaignReviewRequest reviewDetails;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    public static CampaignAuditLog record(PresaleCampaign c,Long actor,String action,CampaignStatus previous,
            String reason,CampaignReviewRequest review,Instant now) {
        CampaignAuditLog a=new CampaignAuditLog();
        a.campaignId=c.getId();a.revision=c.getCurrentRevision();a.campaignVersion=c.getVersion();a.actorAdminId=actor;
        a.action=action;a.fromStatus=previous;a.toStatus=c.getStatus();a.reason=reason.strip();a.reviewDetails=review;a.createdAt=now;
        return a;
    }
}
