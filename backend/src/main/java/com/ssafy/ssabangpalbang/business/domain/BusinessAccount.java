package com.ssafy.ssabangpalbang.business.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Getter
@Entity
@Table(name = "business_account", uniqueConstraints = @UniqueConstraint(
        name = "uq_business_account_owner_request", columnNames = {"owner_member_id", "client_request_id"}
))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BusinessAccount {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_member_id", nullable = false, updatable = false)
    private Long ownerMemberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "business_type", nullable = false, length = 30)
    private BusinessType businessType;

    @Column(name = "client_request_id", nullable = false, updatable = false)
    private UUID clientRequestId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static BusinessAccount draft(Long ownerMemberId, BusinessType businessType,
                                        UUID clientRequestId, Instant now) {
        BusinessAccount account = new BusinessAccount();
        account.ownerMemberId = ownerMemberId;
        account.businessType = businessType;
        account.clientRequestId = clientRequestId;
        account.createdAt = now;
        account.updatedAt = now;
        return account;
    }
}
