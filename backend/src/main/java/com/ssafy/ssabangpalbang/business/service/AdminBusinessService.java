package com.ssafy.ssabangpalbang.business.service;

import com.ssafy.ssabangpalbang.admin.service.AdminAccessService;
import com.ssafy.ssabangpalbang.business.domain.BusinessAuditLog;
import com.ssafy.ssabangpalbang.business.domain.BusinessPartner;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessListResponse;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessResponse;
import com.ssafy.ssabangpalbang.business.repository.BusinessAuditLogRepository;
import com.ssafy.ssabangpalbang.business.repository.BusinessPartnerRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
@Transactional
public class AdminBusinessService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final AdminAccessService access;
    private final BusinessPartnerRepository businesses;
    private final BusinessAuditLogRepository audits;
    private final Clock clock;

    public CreateResult create(Long actorId, BusinessCreateRequest request) {
        access.requireActiveAdmin(actorId);
        String fingerprint = BusinessRequestFingerprint.of(request.details());
        BusinessPartner existing = businesses.findByCreatedByMemberIdAndClientRequestId(actorId, request.clientRequestId())
                .orElse(null);
        if (existing != null) {
            if (!fingerprint.equals(existing.getRequestFingerprint())) {
                throw new BusinessException(ErrorCode.BUSINESS_REQUEST_CONFLICT);
            }
            // A retry after editing returns current data; it must never restore the original payload.
            return new CreateResult(toResponse(existing), true);
        }
        Instant now = now();
        BusinessPartner business = businesses.saveAndFlush(BusinessPartner.create(
                actorId, request.clientRequestId(), fingerprint, request.details().toProfile(), now));
        audits.save(BusinessAuditLog.record(business.getId(), actorId, "CREATE_BUSINESS", business.getVersion(), now));
        return new CreateResult(toResponse(business), false);
    }

    public BusinessResponse get(Long actorId, Long id) {
        access.requireActiveAdmin(actorId);
        return toResponse(businesses.findByIdAndProfileBusinessNameIsNotNull(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_NOT_FOUND)));
    }

    public BusinessListResponse list(Long actorId, int page, int size) {
        access.requireActiveAdmin(actorId);
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        var result = businesses.findByProfileBusinessNameIsNotNull(PageRequest.of(page, size, Sort.by("id").descending()));
        return new BusinessListResponse(result.getContent().stream().map(this::toResponse).toList(),
                page, size, result.getTotalElements(), result.hasNext());
    }

    public BusinessResponse update(Long actorId, Long id, BusinessUpdateRequest request) {
        access.requireActiveAdmin(actorId);
        BusinessPartner business = businesses.findManagedByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_NOT_FOUND));
        if (!business.getVersion().equals(request.version())) {
            throw new BusinessException(ErrorCode.BUSINESS_VERSION_CONFLICT);
        }
        Instant now = now();
        business.update(actorId, request.details().toProfile(), now);
        businesses.saveAndFlush(business);
        audits.save(BusinessAuditLog.record(id, actorId, "UPDATE_BUSINESS", business.getVersion(), now));
        return toResponse(business);
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }

    private BusinessResponse toResponse(BusinessPartner business) {
        return new BusinessResponse(business.getId(), BusinessDetails.from(business.getProfile()), business.getVersion(),
                business.getCreatedByMemberId(), business.getUpdatedByMemberId(),
                business.getCreatedAt().atZone(SEOUL).toOffsetDateTime(),
                business.getUpdatedAt().atZone(SEOUL).toOffsetDateTime());
    }

    public record CreateResult(BusinessResponse response, boolean alreadyCreated) {}
}
