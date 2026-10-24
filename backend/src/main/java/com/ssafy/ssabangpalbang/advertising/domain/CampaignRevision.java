package com.ssafy.ssabangpalbang.advertising.domain;

import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

/** Append-only snapshot; edits always insert a new row. */
@Getter @Entity
@Table(name="presale_campaign_revision",uniqueConstraints=@UniqueConstraint(name="uq_campaign_revision",columnNames={"campaign_id","revision"}))
@NoArgsConstructor(access=AccessLevel.PROTECTED)
public class CampaignRevision {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="campaign_id",nullable=false,updatable=false) private Long campaignId;
    @Column(nullable=false,updatable=false) private Integer revision;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,updatable=false,columnDefinition="jsonb") private CampaignDetails details;
    @Column(name="created_by_member_id",updatable=false) private Long createdByMemberId;
    @Column(name="created_by_admin_id",updatable=false) private Long createdByAdminId;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    public static CampaignRevision snapshot(PresaleCampaign c,CampaignDetails d,Long actor,Instant now) {
        CampaignRevision r=new CampaignRevision();
        r.campaignId=c.getId();r.revision=c.getCurrentRevision();r.details=d;r.createdByAdminId=actor;r.createdAt=now;
        return r;
    }
}
