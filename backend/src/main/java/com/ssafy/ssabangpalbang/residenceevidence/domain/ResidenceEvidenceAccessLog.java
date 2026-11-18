package com.ssafy.ssabangpalbang.residenceevidence.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

/**
 * 관리자 증빙 열람 기록(INF-007/221, PM-010 #6). admin_audit_log와 같은 칸을 두되 별도 테이블이다(Q6 확정).
 * 서명 URL·객체 키는 저장하지 않는다.
 */
@Getter
@Entity
@Table(name = "residence_evidence_access_log")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ResidenceEvidenceAccessLog {

    private static final int MAX_IP_LENGTH = 45;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_account_id", nullable = false)
    private Long adminAccountId;

    @Column(name = "login_id", nullable = false, length = 50)
    private String loginId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ResidenceEvidenceAccessAction action;

    @Column(name = "evidence_file_id", nullable = false)
    private Long evidenceFileId;

    @Column(name = "ip_address", length = MAX_IP_LENGTH)
    private String ipAddress;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public static ResidenceEvidenceAccessLog of(
            Long adminAccountId,
            String loginId,
            ResidenceEvidenceAccessAction action,
            Long evidenceFileId,
            String ipAddress
    ) {
        ResidenceEvidenceAccessLog log = new ResidenceEvidenceAccessLog();
        log.adminAccountId = Objects.requireNonNull(adminAccountId);
        log.loginId = Objects.requireNonNull(loginId);
        log.action = Objects.requireNonNull(action);
        log.evidenceFileId = Objects.requireNonNull(evidenceFileId);
        // X-Real-IP는 클라이언트가 보낼 수 있는 헤더라 길이를 믿지 않는다. 길면 잘라 기록 실패를 막는다.
        log.ipAddress = ipAddress == null || ipAddress.length() <= MAX_IP_LENGTH
                ? ipAddress
                : ipAddress.substring(0, MAX_IP_LENGTH);
        return log;
    }

    @PrePersist
    void prePersist() {
        this.createdAt = Instant.now();
    }
}
