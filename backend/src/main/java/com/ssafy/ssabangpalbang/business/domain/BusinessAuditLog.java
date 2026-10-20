package com.ssafy.ssabangpalbang.business.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Getter
@Entity
@Table(name = "business_audit_log")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BusinessAuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "business_id", nullable = false, updatable = false)
    private Long businessId;

    @Column(name = "application_id", nullable = false, updatable = false)
    private Long applicationId;

    @Column(name = "actor_member_id", nullable = false, updatable = false)
    private Long actorMemberId;

    @Column(nullable = false, updatable = false, length = 30)
    private String action;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static BusinessAuditLog draftCreated(Long businessId, Long applicationId,
                                                Long actorMemberId, Instant now) {
        BusinessAuditLog log = new BusinessAuditLog();
        log.businessId = businessId;
        log.applicationId = applicationId;
        log.actorMemberId = actorMemberId;
        log.action = "CREATE_DRAFT";
        log.createdAt = now;
        return log;
    }
}
