package com.ssafy.ssabangpalbang.broker.domain;

import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.business.domain.BusinessPartner;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="broker_office") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class BrokerOffice {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="business_id",nullable=false,updatable=false) private Long businessId;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="business_id",insertable=false,updatable=false) private BusinessPartner business;
    @Column(name="created_by_admin_id",nullable=false,updatable=false) private Long createdByAdminId;
    @Column(name="updated_by_admin_id",nullable=false) private Long updatedByAdminId;
    @Column(name="client_request_id",nullable=false,updatable=false) private UUID clientRequestId;
    @Column(name="request_fingerprint",nullable=false,updatable=false,length=64) private String requestFingerprint;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,columnDefinition="jsonb") private BrokerDetails details;
    @Column(name="details_revision",nullable=false) private Long detailsRevision;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private BrokerStatus status;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition="jsonb") private BrokerRequests.Review verification;
    @Column(name="confirmed_business_version") private Long confirmedBusinessVersion;
    @Version @Column(name="row_version",nullable=false) private Long version;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    @Column(name="deleted_at") private Instant deletedAt;
    @Column(name="deleted_by_admin_id") private Long deletedByAdminId;

    public static BrokerOffice draft(Long businessId,Long actor,UUID requestId,String fingerprint,BrokerDetails details,Instant now) {
        var o=new BrokerOffice();o.businessId=businessId;o.createdByAdminId=actor;o.updatedByAdminId=actor;
        o.clientRequestId=requestId;o.requestFingerprint=fingerprint;o.details=details;o.detailsRevision=1L;o.status=BrokerStatus.DRAFT;
        o.createdAt=now;o.updatedAt=now;return o;
    }
    public void edit(BrokerDetails d,Long actor,Instant now) {
        // Even an identical draft save is an audited operation; do not depend on clock resolution for @Version.
        detailsRevision=Math.addExact(detailsRevision,1L);
        details=d;status=BrokerStatus.DRAFT;clearVerification();touch(actor,now);
    }
    public void status(BrokerStatus target,Long actor,Instant now) {
        status=target;if(target==BrokerStatus.PENDING_REVIEW)clearVerification();touch(actor,now);
    }
    public void review(BrokerRequests.Review r,Long actor,Instant now) {
        clearVerification();
        status=switch(r.decision()) {case CONFIRM->BrokerStatus.VERIFIED;case NEEDS_CORRECTION->BrokerStatus.NEEDS_CORRECTION;case REJECT->BrokerStatus.REJECTED;};
        if(status==BrokerStatus.VERIFIED) {verification=r;confirmedBusinessVersion=r.businessVersion();}
        touch(actor,now);
    }
    public void delete(Long actor,Instant now) {deletedAt=now;deletedByAdminId=actor;touch(actor,now);}
    private void clearVerification() {verification=null;confirmedBusinessVersion=null;}
    private void touch(Long actor,Instant now) {updatedByAdminId=actor;updatedAt=now;}
}
