package com.ssafy.ssabangpalbang.residenceevidence.service;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceAccessAction;
import com.ssafy.ssabangpalbang.residenceevidence.domain.ResidenceEvidenceAccessLog;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceAccessLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 증빙 열람 기록(residence_evidence_access_log). 호출한 쪽이 뒤에서 실패해도 기록은 남도록 별도 트랜잭션으로 커밋한다.
 * 거부(403) 응답이어도 거부 기록이 남는다.
 */
@Component
@RequiredArgsConstructor
public class ResidenceEvidenceAuditRecorder {

    private final ResidenceEvidenceAccessLogRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordViewed(AdminPrincipal admin, long fileId, String ipAddress) {
        record(admin, ResidenceEvidenceAccessAction.EVIDENCE_VIEWED, fileId, ipAddress);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDenied(AdminPrincipal admin, long fileId, String ipAddress) {
        record(admin, ResidenceEvidenceAccessAction.EVIDENCE_VIEW_DENIED, fileId, ipAddress);
    }

    private void record(
            AdminPrincipal admin,
            ResidenceEvidenceAccessAction action,
            long fileId,
            String ipAddress
    ) {
        repository.save(ResidenceEvidenceAccessLog.of(
                admin.adminId(),
                admin.loginId(),
                action,
                fileId,
                ipAddress
        ));
    }
}
