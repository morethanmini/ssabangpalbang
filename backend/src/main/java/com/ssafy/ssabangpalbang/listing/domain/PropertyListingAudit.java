package com.ssafy.ssabangpalbang.listing.domain;

import com.ssafy.ssabangpalbang.listing.dto.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

@Entity @Table(name="property_listing_audit") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class PropertyListingAudit {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="listing_id",nullable=false,updatable=false) private Long listingId;
    @Column(name="listing_version",nullable=false,updatable=false) private Long listingVersion;
    @Column(name="details_revision",nullable=false,updatable=false) private Long detailsRevision;
    @Column(name="actor_admin_id",nullable=false,updatable=false) private Long actorAdminId;
    @Column(nullable=false,updatable=false,length=30) private String action;
    @Enumerated(EnumType.STRING) @Column(name="from_status",updatable=false,length=20) private ListingStatus fromStatus;
    @Enumerated(EnumType.STRING) @Column(name="to_status",nullable=false,updatable=false,length=20) private ListingStatus toStatus;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,updatable=false,columnDefinition="jsonb") private ListingSnapshot snapshot;
    @JdbcTypeCode(SqlTypes.JSON) @Column(updatable=false,columnDefinition="jsonb") private ListingRequests.Review review;
    @Column(nullable=false,updatable=false,length=500) private String reason;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    public static PropertyListingAudit record(PropertyListing p,Long actor,String action,ListingStatus previous,String reason,
            ListingRequests.Review review,ListingSnapshot snapshot,Instant now) {
        var a=new PropertyListingAudit();a.listingId=p.getId();a.listingVersion=p.getVersion();a.detailsRevision=p.getDetailsRevision();
        a.actorAdminId=actor;a.action=action;a.fromStatus=previous;a.toStatus=p.getStatus();a.reason=reason.strip();a.review=review;a.snapshot=snapshot;a.createdAt=now;return a;
    }
    public ListingResponse.Audit response() {return new ListingResponse.Audit(id,actorAdminId,action,fromStatus,toStatus,listingVersion,detailsRevision,snapshot,review,reason,createdAt);}
    public ListingResponse.Revision revision() {return new ListingResponse.Revision(listingId,detailsRevision,snapshot.details(),snapshot.apartment(),actorAdminId,createdAt);}
}
