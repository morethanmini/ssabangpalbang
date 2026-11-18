package com.ssafy.ssabangpalbang.broker.domain;

import com.ssafy.ssabangpalbang.broker.dto.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

@Entity @Table(name="broker_office_audit") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class BrokerOfficeAudit {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="office_id",nullable=false,updatable=false) private Long officeId;
    @Column(name="office_version",nullable=false,updatable=false) private Long officeVersion;
    @Column(name="actor_admin_id",nullable=false,updatable=false) private Long actorAdminId;
    @Column(nullable=false,updatable=false,length=30) private String action;
    @Enumerated(EnumType.STRING) @Column(name="from_status",updatable=false,length=20) private BrokerStatus fromStatus;
    @Enumerated(EnumType.STRING) @Column(name="to_status",nullable=false,updatable=false,length=20) private BrokerStatus toStatus;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,updatable=false,columnDefinition="jsonb") private BrokerDetails details;
    @JdbcTypeCode(SqlTypes.JSON) @Column(updatable=false,columnDefinition="jsonb") private BrokerRequests.Review review;
    @Column(nullable=false,updatable=false,length=500) private String reason;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    public static BrokerOfficeAudit record(BrokerOffice o,Long actor,String action,BrokerStatus previous,String reason,BrokerRequests.Review review,Instant now) {
        var a=new BrokerOfficeAudit();a.officeId=o.getId();a.officeVersion=o.getVersion();a.actorAdminId=actor;
        a.action=action;a.fromStatus=previous;a.toStatus=o.getStatus();a.details=o.getDetails();a.review=review;a.reason=reason.strip();a.createdAt=now;return a;
    }
    public BrokerOfficeResponse.Audit response() {return new BrokerOfficeResponse.Audit(id,actorAdminId,action,fromStatus,toStatus,officeVersion,details,review,reason,createdAt);}
}
