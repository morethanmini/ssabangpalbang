package com.ssafy.ssabangpalbang.admin.domain;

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

import java.time.Instant;

/**
 * 관리자 로그인·중요 행위 감사 이력(BE-071). 없는 아이디로 실패한 시도는 {@code adminAccountId}가 비어 있다.
 */
@Getter
@Entity
@Table(name = "admin_audit_log")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_account_id")
    private Long adminAccountId;

    @Column(name = "login_id", nullable = false, length = 50)
    private String loginId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private AdminAuditAction action;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static AdminAuditLog of(
            Long adminAccountId,
            String loginId,
            AdminAuditAction action,
            String ipAddress
    ) {
        AdminAuditLog log = new AdminAuditLog();
        log.adminAccountId = adminAccountId;
        log.loginId = loginId;
        log.action = action;
        log.ipAddress = ipAddress;
        return log;
    }
}
