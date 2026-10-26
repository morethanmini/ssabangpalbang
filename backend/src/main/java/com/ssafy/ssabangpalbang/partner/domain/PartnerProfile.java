package com.ssafy.ssabangpalbang.partner.domain;

import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.partner.dto.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.*;

@Entity @Table(name="partner_profile") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class PartnerProfile {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="business_id",nullable=false,updatable=false) private Long businessId;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="business_id",insertable=false,updatable=false) private BusinessPartner business;
    @Enumerated(EnumType.STRING) @Column(name="service_type",nullable=false,length=30) private BusinessType serviceType;
    @ElementCollection @CollectionTable(name="partner_profile_region",joinColumns=@JoinColumn(name="partner_id"))
    @Column(name="region_code",nullable=false,length=5) private Set<String> serviceRegionCodes=new HashSet<>();
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,columnDefinition="jsonb") private PartnerContent content;
    @Column(name="details_revision",nullable=false) private Long detailsRevision;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private PartnerStatus status;
    @Column(name="approved_business_version") private Long approvedBusinessVersion;
    @Column(name="approved_at") private Instant approvedAt;
    @Version @Column(name="row_version",nullable=false) private Long version;
    @Column(name="created_by_admin_id",nullable=false,updatable=false) private Long createdByAdminId;
    @Column(name="updated_by_admin_id",nullable=false) private Long updatedByAdminId;
    @Column(name="client_request_id",nullable=false,updatable=false) private UUID clientRequestId;
    @Column(name="request_fingerprint",nullable=false,updatable=false,length=64) private String requestFingerprint;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    @Column(name="deleted_at") private Instant deletedAt;
    @Column(name="deleted_by_admin_id") private Long deletedByAdminId;

    public static PartnerProfile draft(Long businessId,Long actor,UUID requestId,String fingerprint,PartnerDetails d,Instant now) {
        var p=new PartnerProfile();p.businessId=businessId;p.createdByAdminId=actor;p.updatedByAdminId=actor;
        p.clientRequestId=requestId;p.requestFingerprint=fingerprint;p.serviceType=d.serviceType();p.serviceRegionCodes.addAll(d.serviceRegionCodes());
        p.content=d.content();p.detailsRevision=1L;p.status=PartnerStatus.DRAFT;p.createdAt=now;p.updatedAt=now;return p;
    }
    public PartnerDetails details() {return new PartnerDetails(serviceType,serviceRegionCodes,content);}
    public void edit(PartnerDetails d,Long actor,Instant now) {
        detailsRevision=Math.addExact(detailsRevision,1L);serviceType=d.serviceType();serviceRegionCodes.clear();serviceRegionCodes.addAll(d.serviceRegionCodes());
        content=d.content();status=PartnerStatus.DRAFT;clearApproval();touch(actor,now);
    }
    public void status(PartnerStatus target,Long actor,Instant now) {status=target;if(target==PartnerStatus.PENDING_REVIEW)clearApproval();touch(actor,now);}
    public void review(PartnerRequests.Review r,Long actor,Instant now) {
        clearApproval();status=switch(r.decision()){case APPROVE->PartnerStatus.ACTIVE;case NEEDS_CORRECTION->PartnerStatus.NEEDS_CORRECTION;case REJECT->PartnerStatus.REJECTED;};
        if(status==PartnerStatus.ACTIVE){approvedAt=now;approvedBusinessVersion=r.businessVersion();}touch(actor,now);
    }
    public void delete(Long actor,Instant now) {deletedAt=now;deletedByAdminId=actor;touch(actor,now);}
    private void clearApproval() {approvedAt=null;approvedBusinessVersion=null;}
    private void touch(Long actor,Instant now) {updatedByAdminId=actor;updatedAt=now;}
}
