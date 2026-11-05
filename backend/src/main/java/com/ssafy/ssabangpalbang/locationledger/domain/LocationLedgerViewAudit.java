package com.ssafy.ssabangpalbang.locationledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.Objects;

/**
 * 관리자 원장 열람·거부 기록(BE-032, V101 `location_ledger_view_audit`). 관리자 접근 기록이라 1년 보관(PM-010 #6)이고
 * 회원 탈퇴 파기 대상이 아니다. 원장 내용은 넣지 않는다.
 */
@Getter
@Entity
@Immutable
@Table(name = "location_ledger_view_audit")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LocationLedgerViewAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_account_id", nullable = false, updatable = false)
    private Long adminAccountId;

    @Column(name = "login_id", nullable = false, updatable = false, length = 50)
    private String loginId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private LocationLedgerViewAction action;

    /** 열람 대상 회원 ID. 거부 기록은 회원 존재 확인 전에 남기므로 FK가 없다. */
    @Column(name = "target_member_id", nullable = false, updatable = false)
    private Long targetMemberId;

    @Column(name = "ip_address", updatable = false, length = 45)
    private String ipAddress;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static LocationLedgerViewAudit of(
            Long adminAccountId,
            String loginId,
            LocationLedgerViewAction action,
            Long targetMemberId,
            String ipAddress
    ) {
        LocationLedgerViewAudit audit = new LocationLedgerViewAudit();
        audit.adminAccountId = Objects.requireNonNull(adminAccountId, "adminAccountId");
        audit.loginId = Objects.requireNonNull(loginId, "loginId");
        audit.action = Objects.requireNonNull(action, "action");
        audit.targetMemberId = Objects.requireNonNull(targetMemberId, "targetMemberId");
        audit.ipAddress = ipAddress;
        return audit;
    }
}
