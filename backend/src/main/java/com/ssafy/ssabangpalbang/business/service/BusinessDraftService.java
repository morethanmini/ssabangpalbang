package com.ssafy.ssabangpalbang.business.service;

import com.ssafy.ssabangpalbang.business.domain.BusinessAccount;
import com.ssafy.ssabangpalbang.business.domain.BusinessApplication;
import com.ssafy.ssabangpalbang.business.domain.BusinessAuditLog;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDraftCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessDraftResponse;
import com.ssafy.ssabangpalbang.business.repository.BusinessAccountRepository;
import com.ssafy.ssabangpalbang.business.repository.BusinessApplicationRepository;
import com.ssafy.ssabangpalbang.business.repository.BusinessAuditLogRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class BusinessDraftService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final MemberRepository memberRepository;
    private final BusinessAccountRepository accountRepository;
    private final BusinessApplicationRepository applicationRepository;
    private final BusinessAuditLogRepository auditLogRepository;
    private final Clock clock;

    @Transactional
    public CreateResult create(Long memberId, BusinessDraftCreateRequest request) {
        // Lock before the idempotency lookup: concurrent retries must see the committed first result.
        Member member = memberRepository.findByIdForUpdate(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.getStatus() != MemberStatus.ACTIVE || member.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.AUTH_MEMBER_WITHDRAWN);
        }

        BusinessAccount existing = accountRepository
                .findByOwnerMemberIdAndClientRequestId(memberId, request.clientRequestId()).orElse(null);
        if (existing != null) {
            if (existing.getBusinessType() != request.businessType()) {
                throw new BusinessException(ErrorCode.BUSINESS_DRAFT_REQUEST_CONFLICT);
            }
            BusinessApplication application = applicationRepository
                    .findByBusinessIdAndVersion(existing.getId(), 1)
                    .orElseThrow(() -> new IllegalStateException("Initial business application is missing"));
            return new CreateResult(toResponse(existing, application), true);
        }

        // PostgreSQL stores microseconds. Normalize before returning the first response as well.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        BusinessAccount account = accountRepository.save(
                BusinessAccount.draft(memberId, request.businessType(), request.clientRequestId(), now));
        BusinessApplication application = applicationRepository.save(
                BusinessApplication.initialDraft(account.getId(), now));
        auditLogRepository.save(BusinessAuditLog.draftCreated(
                account.getId(), application.getId(), memberId, now));
        return new CreateResult(toResponse(account, application), false);
    }

    private BusinessDraftResponse toResponse(BusinessAccount account, BusinessApplication application) {
        return new BusinessDraftResponse(
                account.getId(), application.getId(), account.getBusinessType(),
                application.getStatus(), application.getVersion(),
                account.getCreatedAt().atZone(SEOUL).toOffsetDateTime()
        );
    }

    public record CreateResult(BusinessDraftResponse response, boolean alreadyCreated) {
    }
}
