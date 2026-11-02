package com.ssafy.ssabangpalbang.business.service;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.business.domain.BusinessAuditLog;
import com.ssafy.ssabangpalbang.business.domain.BusinessPartner;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessStatusChangeRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDeleteRequest;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessAuditListResponse;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessAuditResponse;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessLinksResponse;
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
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class AdminBusinessService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final AdminBmAccessService access;
    private final BusinessPartnerRepository businesses;
    private final BusinessAuditLogRepository audits;
    private final Clock clock;

    public CreateResult create(BusinessCreateRequest request) {
        Long actorId = access.requireActiveBmAdmin();
        String fingerprint = BusinessRequestFingerprint.of(request.details());
        BusinessPartner existing = businesses.findByCreatedByAdminIdAndClientRequestId(actorId, request.clientRequestId())
                .orElse(null);
        if (existing != null) {
            if (!fingerprint.equals(existing.getRequestFingerprint())) {
                throw new BusinessException(ErrorCode.BUSINESS_REQUEST_CONFLICT);
            }
            if (existing.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.BUSINESS_DELETED);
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

    public BusinessResponse get(Long id) {
        access.requireActiveBmAdmin();
        return toResponse(businesses.findByIdAndProfileBusinessNameIsNotNullAndDeletedAtIsNull(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_NOT_FOUND)));
    }

    /** {@code types}가 비어 있으면 모든 유형을 돌려준다. */
    public BusinessListResponse list(List<BusinessType> types, int page, int size) {
        access.requireActiveBmAdmin();
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        var pageable = PageRequest.of(page, size, Sort.by("id").descending());
        var result = types == null || types.isEmpty()
                ? businesses.findByProfileBusinessNameIsNotNullAndDeletedAtIsNull(pageable)
                : businesses.findByProfileBusinessTypeInAndProfileBusinessNameIsNotNullAndDeletedAtIsNull(types, pageable);
        return new BusinessListResponse(result.getContent().stream().map(this::toResponse).toList(),
                page, size, result.getTotalElements(), result.hasNext());
    }

    /** 삭제된 업체의 이력도 관리자에게 돌려준다. */
    public BusinessAuditListResponse audits(Long id, int page, int size) {
        access.requireActiveBmAdmin();
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        if (!businesses.existsByIdAndProfileBusinessNameIsNotNull(id)) {
            throw new BusinessException(ErrorCode.BUSINESS_NOT_FOUND);
        }
        var result = audits.findByBusinessId(id, PageRequest.of(page, size, Sort.by("id").descending()));
        return new BusinessAuditListResponse(result.getContent().stream().map(this::toAuditResponse).toList(),
                page, size, result.getTotalElements(), result.hasNext());
    }

    public BusinessLinksResponse links(Long id) {
        access.requireActiveBmAdmin();
        if (businesses.findByIdAndProfileBusinessNameIsNotNullAndDeletedAtIsNull(id).isEmpty()) {
            throw new BusinessException(ErrorCode.BUSINESS_NOT_FOUND);
        }
        return new BusinessLinksResponse(businesses.countCampaigns(id), businesses.countPartnerProfiles(id),
                businesses.countBrokerOffices(id), businesses.countListings(id));
    }

    public BusinessResponse update(Long id, BusinessUpdateRequest request) {
        Long actorId = access.requireActiveBmAdmin();
        BusinessPartner business = lockVersion(id, request.version());
        Instant now = now();
        business.update(actorId, request.details().toProfile(), now);
        businesses.saveAndFlush(business);
        audits.save(BusinessAuditLog.record(id, actorId, "UPDATE_BUSINESS", business.getVersion(), now));
        return toResponse(business);
    }

    public BusinessResponse changeStatus(Long id, BusinessStatusChangeRequest request) {
        Long actorId = access.requireActiveBmAdmin();
        BusinessPartner business = lockVersion(id, request.version());
        validateReason(request.reason());
        var previous = business.getStatus();
        if (!previous.canTransitionTo(request.status())) {
            throw new BusinessException(ErrorCode.BUSINESS_STATUS_TRANSITION_INVALID);
        }
        Instant now = now();
        business.changeStatus(actorId, request.status(), now);
        businesses.saveAndFlush(business);
        audits.save(BusinessAuditLog.lifecycle(id, actorId, "CHANGE_BUSINESS_STATUS", business.getVersion(),
                now, previous, business.getStatus(), request.reason()));
        return toResponse(business);
    }

    public void delete(Long id, BusinessDeleteRequest request) {
        Long actorId = access.requireActiveBmAdmin();
        BusinessPartner business = lockVersion(id, request.version());
        validateReason(request.reason());
        Instant now = now();
        business.softDelete(actorId, now);
        businesses.saveAndFlush(business);
        audits.save(BusinessAuditLog.lifecycle(id, actorId, "DELETE_BUSINESS", business.getVersion(),
                now, business.getStatus(), null, request.reason()));
    }

    private BusinessPartner lockVersion(Long id, Long version) {
        if (version == null || version < 0) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        BusinessPartner business = businesses.findManagedByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_NOT_FOUND));
        if (!business.getVersion().equals(version)) throw new BusinessException(ErrorCode.BUSINESS_VERSION_CONFLICT);
        return business;
    }

    private void validateReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 500) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }

    private BusinessResponse toResponse(BusinessPartner business) {
        return new BusinessResponse(business.getId(), BusinessDetails.from(business.getProfile()), business.getVersion(),
                business.getStatus(), business.isDisplayEligible(),
                business.getCreatedByAdminId(), business.getUpdatedByAdminId(), business.hasLegacyActorHistory(),
                business.getCreatedAt().atZone(SEOUL).toOffsetDateTime(),
                business.getUpdatedAt().atZone(SEOUL).toOffsetDateTime());
    }

    private BusinessAuditResponse toAuditResponse(BusinessAuditLog log) {
        return new BusinessAuditResponse(log.getId(), log.getActorAdminId(), log.getAction(), log.getFromStatus(),
                log.getToStatus(), log.getBusinessVersion(), log.getReason(),
                log.getCreatedAt().atZone(SEOUL).toOffsetDateTime());
    }

    public record CreateResult(BusinessResponse response, boolean alreadyCreated) {}
}
