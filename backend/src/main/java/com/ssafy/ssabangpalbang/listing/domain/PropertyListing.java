package com.ssafy.ssabangpalbang.listing.domain;

import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.broker.domain.BrokerOffice;
import com.ssafy.ssabangpalbang.listing.dto.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="property_listing") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class PropertyListing {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="office_id",nullable=false,updatable=false) private Long officeId;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="office_id",insertable=false,updatable=false) private BrokerOffice office;
    @Column(name="source_reference",nullable=false,updatable=false,length=100) private String sourceReference;
    @Column(name="apartment_id",nullable=false) private Long apartmentId;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="apartment_id",insertable=false,updatable=false) private Apartment apartment;
    @Enumerated(EnumType.STRING) @Column(name="trade_type",length=20) private ListingContent.TradeType tradeType;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,columnDefinition="jsonb") private ListingContent content;
    @Column(name="details_revision",nullable=false) private Long detailsRevision;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private ListingStatus status;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition="jsonb") private ListingApproval approval;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,columnDefinition="jsonb")
    @org.hibernate.annotations.ColumnDefault("'{}'") private ListingLifecycle lifecycle=ListingLifecycle.empty();
    @Version @Column(name="row_version",nullable=false) private Long version;
    @Column(name="created_by_admin_id",nullable=false,updatable=false) private Long createdByAdminId;
    @Column(name="updated_by_admin_id",nullable=false) private Long updatedByAdminId;
    @Column(name="client_request_id",nullable=false,updatable=false) private UUID clientRequestId;
    @Column(name="request_fingerprint",nullable=false,updatable=false,length=64) private String requestFingerprint;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    @Column(name="updated_at",nullable=false) private Instant updatedAt;
    @Column(name="deleted_at") private Instant deletedAt;
    @Column(name="deleted_by_admin_id") private Long deletedByAdminId;

    public static PropertyListing draft(ListingRequests.Create r,Long actor,String fingerprint,Instant now) {
        var p=new PropertyListing();p.officeId=r.officeId();p.sourceReference=r.sourceReference();p.apartmentId=r.details().apartmentId();
        p.content=r.details().content();p.tradeType=p.content.tradeType();p.detailsRevision=1L;p.status=ListingStatus.DRAFT;
        p.createdByAdminId=actor;p.updatedByAdminId=actor;p.clientRequestId=r.clientRequestId();p.requestFingerprint=fingerprint;p.createdAt=now;p.updatedAt=now;return p;
    }
    public ListingDetails details() {return new ListingDetails(apartmentId,content);}
    public void edit(ListingDetails d,Long actor,Instant now) {
        apartmentId=d.apartmentId();content=d.content();tradeType=content.tradeType();detailsRevision=Math.addExact(detailsRevision,1L);
        status=ListingStatus.DRAFT;approval=null;touch(actor,now);
    }
    public void status(ListingStatus target,Long actor,Instant now) {status=target;if(target==ListingStatus.PENDING_REVIEW)approval=null;touch(actor,now);}
    public void review(ListingRequests.Review r,ApartmentIdentity apartment,Long actor,Instant now) {
        status=switch(r.decision()){case APPROVE->ListingStatus.ACTIVE;case NEEDS_CORRECTION->ListingStatus.NEEDS_CORRECTION;case REJECT->ListingStatus.REJECTED;};
        approval=status==ListingStatus.ACTIVE?new ListingApproval(r.businessVersion(),r.officeVersion(),detailsRevision,apartment,now):null;touch(actor,now);
    }
    public void delete(Long actor,Instant now) {deletedAt=now;deletedByAdminId=actor;touch(actor,now);}
    public void lifecycle(ListingLifecycle value,Long actor,Instant now){lifecycle=value;touch(actor,now);}
    public void resetReview(Long actor,Instant now){status=ListingStatus.DRAFT;approval=null;touch(actor,now);}
    public void restore(Long actor,Instant now){deletedAt=null;deletedByAdminId=null;resetReview(actor,now);}
    private void touch(Long actor,Instant now) {updatedByAdminId=actor;updatedAt=now;}
}
