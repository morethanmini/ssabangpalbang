package com.ssafy.ssabangpalbang.advertising.domain;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Getter
@Entity
@Table(name="presale_campaign", uniqueConstraints=@UniqueConstraint(name="uq_campaign_actor_request",
        columnNames={"created_by_member_id","client_request_id"}))
@NoArgsConstructor(access=AccessLevel.PROTECTED)
public class PresaleCampaign {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="business_id",nullable=false,updatable=false) private Long businessId;
    @Column(name="created_by_member_id",nullable=false,updatable=false) private Long createdByMemberId;
    @Column(name="updated_by_member_id",nullable=false) private Long updatedByMemberId;
    @Column(name="client_request_id",nullable=false,updatable=false) private UUID clientRequestId;
    @Column(name="request_fingerprint",nullable=false,updatable=false,length=64) private String requestFingerprint;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private CampaignStatus status;
    @Column(name="current_revision",nullable=false) private Integer currentRevision;
    @Column(name="approved_revision") private Integer approvedRevision;
    @Version @Column(name="row_version",nullable=false) private Long version;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    @Column(name="deleted_at") private Instant deletedAt;
    @Column(name="deleted_by_member_id") private Long deletedByMemberId;

    public static PresaleCampaign draft(Long businessId,Long actorId,UUID requestId,String fingerprint,Instant now) {
        PresaleCampaign c=new PresaleCampaign();
        c.businessId=businessId; c.createdByMemberId=actorId; c.updatedByMemberId=actorId;
        c.clientRequestId=requestId; c.requestFingerprint=fingerprint; c.status=CampaignStatus.DRAFT;
        c.currentRevision=1; c.version=0L; c.createdAt=now; c.updatedAt=now;
        return c;
    }

    public void edit(Long actorId,Instant now) {
        requireNotDeleted();
        currentRevision=Math.addExact(currentRevision,1); approvedRevision=null; status=CampaignStatus.DRAFT;
        touch(actorId,now);
    }
    public void changeStatus(CampaignStatus target,Long actorId,Instant now) {
        requireNotDeleted();
        if (!status.canTransitionTo(target)) throw new BusinessException(ErrorCode.CAMPAIGN_STATUS_INVALID);
        status=target;
        if (target==CampaignStatus.DRAFT || target==CampaignStatus.PENDING_REVIEW) approvedRevision=null;
        touch(actorId,now);
    }
    public void approve(int revision,Long actorId,Instant now) {
        requireNotDeleted();
        if (status!=CampaignStatus.PENDING_REVIEW) throw new BusinessException(ErrorCode.CAMPAIGN_STATUS_INVALID);
        if (revision!=currentRevision) throw new BusinessException(ErrorCode.CAMPAIGN_REVISION_CONFLICT);
        approvedRevision=revision; status=CampaignStatus.APPROVED; touch(actorId,now);
    }
    public void softDelete(Long actorId,Instant now) {
        requireNotDeleted(); deletedAt=now; deletedByMemberId=actorId; touch(actorId,now);
    }
    private void requireNotDeleted() {
        if (deletedAt!=null) throw new BusinessException(ErrorCode.CAMPAIGN_DELETED);
    }
    private void touch(Long actorId,Instant now) { updatedByMemberId=actorId; updatedAt=now; }
}
