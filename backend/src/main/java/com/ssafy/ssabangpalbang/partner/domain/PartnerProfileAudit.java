package com.ssafy.ssabangpalbang.partner.domain;

import com.ssafy.ssabangpalbang.partner.dto.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

@Entity @Table(name="partner_profile_audit") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class PartnerProfileAudit {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="partner_id",nullable=false,updatable=false) private Long partnerId;
    @Column(name="partner_version",nullable=false,updatable=false) private Long partnerVersion;
    @Column(name="actor_admin_id",nullable=false,updatable=false) private Long actorAdminId;
    @Column(nullable=false,updatable=false,length=30) private String action;
    @Enumerated(EnumType.STRING) @Column(name="from_status",updatable=false,length=20) private PartnerStatus fromStatus;
    @Enumerated(EnumType.STRING) @Column(name="to_status",nullable=false,updatable=false,length=20) private PartnerStatus toStatus;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,updatable=false,columnDefinition="jsonb") private PartnerDetails details;
    @JdbcTypeCode(SqlTypes.JSON) @Column(updatable=false,columnDefinition="jsonb") private PartnerRequests.Review review;
    @Column(nullable=false,updatable=false,length=500) private String reason;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    public static PartnerProfileAudit record(PartnerProfile p,Long actor,String action,PartnerStatus previous,String reason,PartnerRequests.Review review,Instant now) {
        var a=new PartnerProfileAudit();a.partnerId=p.getId();a.partnerVersion=p.getVersion();a.actorAdminId=actor;a.action=action;a.fromStatus=previous;
        a.toStatus=p.getStatus();a.details=p.details();a.review=review;a.reason=reason.strip();a.createdAt=now;return a;
    }
    public PartnerProfileResponse.Audit response() {return new PartnerProfileResponse.Audit(id,actorAdminId,action,fromStatus,toStatus,partnerVersion,details,review,reason,createdAt);}
}
