package com.ssafy.ssabangpalbang.visitreview.certification;

import com.ssafy.ssabangpalbang.admin.domain.AdminAuditAction;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRepository.OverrideRecord;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.Decision;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationOverrideRequest;
import com.ssafy.ssabangpalbang.visitreview.certification.dto.AdminVisitCertificationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 관리자 스터디 임장 인증 확인·보정(BE-073 2단계, PM-025 #8). 보정은 계산값을 덮는 예외 행을 추가만 하며,
 * 같은 행이 감사 기록이다(누가·언제·무엇을·왜). 조회와 실제 보정은 BE-071 감사 기록(admin_audit_log, IP 포함)에도 남긴다.
 * 자동 보정은 하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class AdminVisitCertificationService {

    private final VisitCertificationRepository repository;
    private final VisitCertificationService certificationService;

    /** 참여 세션·시각을 보여 주므로 열람을 BE-071 감사 기록에 남긴다. */
    @Transactional
    public AdminVisitCertificationResponse view(AdminPrincipal admin, String ipAddress, long memberId, long apartmentId) {
        requireSubject(memberId, apartmentId);
        repository.insertAudit(admin.adminId(), admin.loginId(),
                AdminAuditAction.VISIT_CERTIFICATION_VIEWED.name(), ipAddress, memberId);
        return snapshot(memberId, apartmentId, false);
    }

    /**
     * 보정을 남긴다. 지금 효력이 있는 마지막 보정과 같은 동작이면(재전송·중복 클릭) 새 행을 만들지 않는다.
     * 보정이 하나도 없을 때의 CLEAR도 바뀌는 것이 없어 기록하지 않는다.
     */
    @Transactional
    public AdminVisitCertificationResponse override(
            AdminPrincipal admin,
            String ipAddress,
            AdminVisitCertificationOverrideRequest request
    ) {
        long memberId = request.memberId();
        long apartmentId = request.apartmentId();
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.isEmpty() || reason.length() > 500) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        // 존재 확인·이력 조회보다 먼저 잠근다(격리 수준이 바뀌어도 잠금 뒤 스냅숏을 읽게).
        repository.lockSubject(memberId, apartmentId);
        requireSubject(memberId, apartmentId);
        if (!repository.memberActive(memberId)) {
            // 탈퇴(유예 포함) 회원에게는 새 보정·사유를 남기지 않는다. 조회는 가능하다.
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }

        List<OverrideRecord> history = repository.history(memberId, apartmentId);
        VisitCertificationAction latest = history.isEmpty()
                ? VisitCertificationAction.CLEAR
                : history.get(history.size() - 1).action();
        boolean changed = latest != request.action();
        if (changed) {
            repository.insertOverride(
                    memberId, apartmentId, request.action(), reason, admin.adminId(), admin.loginId()
            );
            repository.insertAudit(admin.adminId(), admin.loginId(),
                    AdminAuditAction.VISIT_CERTIFICATION_OVERRIDDEN.name(), ipAddress, memberId);
        }
        return snapshot(memberId, apartmentId, changed);
    }

    private void requireSubject(long memberId, long apartmentId) {
        if (!repository.memberExists(memberId)) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        if (!repository.apartmentExists(apartmentId)) {
            throw new BusinessException(ErrorCode.APARTMENT_NOT_FOUND);
        }
    }

    private AdminVisitCertificationResponse snapshot(long memberId, long apartmentId, boolean changed) {
        List<AdminVisitCertificationResponse.Participation> participations = repository
                .participations(memberId, apartmentId).stream()
                .map(p -> new AdminVisitCertificationResponse.Participation(
                        p.fieldSessionId(), p.studyId(), p.startedAt(), p.endedAt(), p.endReason(), p.stayDurationSec()))
                .toList();
        List<AdminVisitCertificationResponse.OverrideHistory> overrides = repository
                .history(memberId, apartmentId).stream()
                .map(o -> new AdminVisitCertificationResponse.OverrideHistory(
                        o.id(), o.action(), o.reason(), o.adminLoginId(), o.createdAt()))
                .toList();
        Decision decision = certificationService.currentDecision(apartmentId, memberId);
        return new AdminVisitCertificationResponse(
                memberId, apartmentId, decision.certified(), decision.source(),
                !participations.isEmpty(), participations, overrides, changed
        );
    }
}
