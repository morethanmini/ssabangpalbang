package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.admin.domain.AdminAuditAction;
import com.ssafy.ssabangpalbang.admin.domain.AdminAuditLog;
import com.ssafy.ssabangpalbang.admin.repository.AdminAuditLogRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 원장 열람·거부 기록(admin_audit_log, D3). 거부(403) 응답이어도 기록이 남도록 별도 트랜잭션으로 커밋한다.
 */
@Component
@RequiredArgsConstructor
public class LocationLedgerAuditRecorder {

    static final String TARGET_TYPE = "MEMBER";

    private final AdminAuditLogRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordViewed(AdminPrincipal admin, long memberId, String ipAddress) {
        record(admin, AdminAuditAction.LOCATION_LEDGER_VIEWED, memberId, ipAddress);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDenied(AdminPrincipal admin, long memberId, String ipAddress) {
        record(admin, AdminAuditAction.LOCATION_LEDGER_VIEW_DENIED, memberId, ipAddress);
    }

    private void record(AdminPrincipal admin, AdminAuditAction action, long memberId, String ipAddress) {
        repository.save(AdminAuditLog.ofTarget(
                admin.adminId(),
                admin.loginId(),
                action,
                ipAddress,
                TARGET_TYPE,
                memberId
        ));
    }
}
