package com.ssafy.ssabangpalbang.residenceevidence.service;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import com.ssafy.ssabangpalbang.residenceevidence.dto.response.ResidenceEvidenceViewUrlResponse;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage;
import com.ssafy.ssabangpalbang.residenceevidence.gateway.ResidenceEvidenceStorage.ViewUrl;
import com.ssafy.ssabangpalbang.residenceevidence.repository.ResidenceEvidenceFileRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

/**
 * 관리자 증빙 열람 URL 발급(INF-007/221 Contracts B-1).
 *
 * <p>순서: 기능 스위치 → 지정 관리자(거부 시 기록 후 403) → 행 상태 → 게이트웨이(응답 검증 포함) → 열람 기록 커밋 → 응답.
 * 열람 기록 저장이 실패하면 URL을 돌려주지 않는다. 이 서비스는 트랜잭션을 열지 않는다(기록은 각자 커밋).
 */
@Service
@RequiredArgsConstructor
public class ResidenceEvidenceViewService {

    private static final Logger log = LoggerFactory.getLogger(ResidenceEvidenceViewService.class);

    private final ResidenceEvidenceProperties properties;
    private final ResidenceEvidenceFileRepository repository;
    private final ResidenceEvidenceStorage storage;
    private final ResidenceEvidenceAuditRecorder auditRecorder;
    private final Clock clock;

    public ResidenceEvidenceViewUrlResponse issueViewUrl(AdminPrincipal admin, String ipAddress, long fileId) {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_UNAVAILABLE);
        }
        if (!properties.isReviewer(admin.adminId())) {
            auditRecorder.recordDenied(admin, fileId, ipAddress);
            throw new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_REVIEWER_REQUIRED);
        }
        Instant now = clock.instant();
        String objectKey = repository.findById(fileId)
                .filter(file -> file.isViewable(now))
                .map(file -> file.getObjectKey())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESIDENCE_EVIDENCE_NOT_FOUND));
        ViewUrl viewUrl;
        try {
            viewUrl = storage.viewUrl(objectKey);
        } catch (BusinessException exception) {
            log.warn(
                    "[residence-evidence] 열람 URL을 발급하지 못했습니다. fileId={} code={}",
                    fileId,
                    exception.getErrorCode().getCode()
            );
            throw exception;
        }
        auditRecorder.recordViewed(admin, fileId, ipAddress);
        return new ResidenceEvidenceViewUrlResponse(fileId, viewUrl.url(), viewUrl.expiresAt());
    }
}
