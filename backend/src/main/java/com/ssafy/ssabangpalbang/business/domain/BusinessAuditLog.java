package com.ssafy.ssabangpalbang.business.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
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

    @Column(name = "business_version", updatable = false)
    private Long businessVersion;

    @Column(name = "actor_member_id", updatable = false)
    private Long actorMemberId;

    @Column(name = "actor_admin_id", updatable = false)
    private Long actorAdminId;

    @Column(nullable = false, updatable = false, length = 30)
    private String action;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 20)
    private BusinessStatus fromStatus;
    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", updatable = false, length = 20)
    private BusinessStatus toStatus;
    @Column(updatable = false, length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static BusinessAuditLog record(Long businessId, Long adminId, String action,
                                          Long businessVersion, Instant now) {
        BusinessAuditLog log = new BusinessAuditLog();
        log.businessId = businessId;
        log.businessVersion = businessVersion;
        log.actorAdminId = adminId;
        log.action = action;
        log.createdAt = now;
        return log;
    }

    public static BusinessAuditLog lifecycle(Long businessId, Long adminId, String action,
            Long version, Instant now, BusinessStatus from, BusinessStatus to, String reason) {
        BusinessAuditLog log = record(businessId, adminId, action, version, now);
        log.fromStatus = from;
        log.toStatus = to;
        log.reason = reason;
        return log;
    }
}
