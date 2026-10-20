package com.ssafy.ssabangpalbang.business.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Getter
@Entity
@Table(name = "business_account", uniqueConstraints = @UniqueConstraint(
        name = "uq_business_account_creator_request", columnNames = {"created_by_member_id", "client_request_id"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BusinessPartner {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Embedded
    private BusinessProfile profile;

    @Column(name = "created_by_member_id", nullable = false, updatable = false)
    private Long createdByMemberId;
    @Column(name = "updated_by_member_id")
    private Long updatedByMemberId;
    @Column(name = "client_request_id", nullable = false, updatable = false)
    private UUID clientRequestId;
    @Column(name = "request_fingerprint", updatable = false, length = 64)
    private String requestFingerprint;
    @Version
    @Column(name = "row_version", nullable = false)
    private Long version;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static BusinessPartner create(Long actorId, UUID requestId, String fingerprint,
                                         BusinessProfile profile, Instant now) {
        BusinessPartner business = new BusinessPartner();
        business.createdByMemberId = actorId;
        business.updatedByMemberId = actorId;
        business.clientRequestId = requestId;
        business.requestFingerprint = fingerprint;
        business.profile = profile;
        business.createdAt = now;
        business.updatedAt = now;
        return business;
    }

    public void update(Long actorId, BusinessProfile profile, Instant now) {
        this.profile = profile;
        this.updatedByMemberId = actorId;
        this.updatedAt = now;
    }
}
