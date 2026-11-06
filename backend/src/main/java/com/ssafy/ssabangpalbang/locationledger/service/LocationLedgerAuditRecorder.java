package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationLedgerViewAction;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationLedgerViewAudit;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationLedgerViewAuditRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 원장 열람·거부 기록(`location_ledger_view_audit`, V103). 거부(403) 응답이어도 기록이 남도록 별도 트랜잭션으로 커밋한다.
 * `admin_audit_log`의 CHECK를 바꾸지 않으려고 거주 증빙 열람 기록과 같은 방식의 전용 테이블을 쓴다.
 */
@Component
@RequiredArgsConstructor
public class LocationLedgerAuditRecorder {

    private final LocationLedgerViewAuditRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordViewed(AdminPrincipal admin, long memberId, String ipAddress) {
        record(admin, LocationLedgerViewAction.LOCATION_LEDGER_VIEWED, memberId, ipAddress);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDenied(AdminPrincipal admin, long memberId, String ipAddress) {
        record(admin, LocationLedgerViewAction.LOCATION_LEDGER_VIEW_DENIED, memberId, ipAddress);
    }

    private void record(AdminPrincipal admin, LocationLedgerViewAction action, long memberId, String ipAddress) {
        repository.save(LocationLedgerViewAudit.of(
                admin.adminId(),
                admin.loginId(),
                action,
                memberId,
                ipAddress
        ));
    }
}
