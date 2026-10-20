package com.ssafy.ssabangpalbang.business;

import com.ssafy.ssabangpalbang.business.domain.BusinessAccount;
import com.ssafy.ssabangpalbang.business.domain.BusinessApplication;
import com.ssafy.ssabangpalbang.business.domain.BusinessAuditLog;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDraftCreateRequest;
import com.ssafy.ssabangpalbang.business.repository.BusinessAccountRepository;
import com.ssafy.ssabangpalbang.business.repository.BusinessApplicationRepository;
import com.ssafy.ssabangpalbang.business.repository.BusinessAuditLogRepository;
import com.ssafy.ssabangpalbang.business.service.BusinessDraftService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BusinessDraftServiceTest {
    @Mock MemberRepository members;
    @Mock BusinessAccountRepository accounts;
    @Mock BusinessApplicationRepository applications;
    @Mock BusinessAuditLogRepository audits;
    private BusinessDraftService service;
    private final Instant now = Instant.parse("2026-10-20T01:02:03.123456789Z");
    private final BusinessDraftCreateRequest request =
            new BusinessDraftCreateRequest(BusinessType.MOVING_PARTNER, UUID.randomUUID());

    @BeforeEach
    void setup() {
        service = new BusinessDraftService(members, accounts, applications, audits,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void createsOwnedDraftAndAuditWithSameDatabasePrecisionTime() {
        activeMember();
        when(accounts.save(any())).thenAnswer(call -> withId(call.getArgument(0), 10L));
        when(applications.save(any())).thenAnswer(call -> withId(call.getArgument(0), 20L));

        var result = service.create(1L, request);

        assertThat(result.alreadyCreated()).isFalse();
        assertThat(result.response().businessId()).isEqualTo(10L);
        assertThat(result.response().applicationId()).isEqualTo(20L);
        assertThat(result.response().createdAt().toInstant()).isEqualTo(Instant.parse("2026-10-20T01:02:03.123456Z"));
        var account = ArgumentCaptor.forClass(BusinessAccount.class);
        var application = ArgumentCaptor.forClass(BusinessApplication.class);
        var audit = ArgumentCaptor.forClass(BusinessAuditLog.class);
        var order = inOrder(members, accounts, applications, audits);
        order.verify(members).findByIdForUpdate(1L);
        order.verify(accounts).findByOwnerMemberIdAndClientRequestId(1L, request.clientRequestId());
        order.verify(accounts).save(account.capture());
        order.verify(applications).save(application.capture());
        order.verify(audits).save(audit.capture());
        assertThat(account.getValue().getOwnerMemberId()).isEqualTo(1L);
        assertThat(application.getValue().getBusinessId()).isEqualTo(10L);
        assertThat(application.getValue().getVersion()).isEqualTo(1);
        assertThat(application.getValue().getStatus().name()).isEqualTo("DRAFT");
        assertThat(audit.getValue().getBusinessId()).isEqualTo(10L);
        assertThat(audit.getValue().getApplicationId()).isEqualTo(20L);
        assertThat(audit.getValue().getActorMemberId()).isEqualTo(1L);
        assertThat(audit.getValue().getAction()).isEqualTo("CREATE_DRAFT");
        assertThat(audit.getValue().getCreatedAt()).isEqualTo(account.getValue().getCreatedAt())
                .isEqualTo(application.getValue().getCreatedAt());
    }

    @Test
    void replayDoesNotSaveAnything() {
        activeMember();
        var account = withId(BusinessAccount.draft(1L, request.businessType(), request.clientRequestId(), now), 10L);
        var application = withId(BusinessApplication.initialDraft(10L, now), 20L);
        when(accounts.findByOwnerMemberIdAndClientRequestId(1L, request.clientRequestId()))
                .thenReturn(Optional.of(account));
        when(applications.findByBusinessIdAndVersion(10L, 1)).thenReturn(Optional.of(application));

        assertThat(service.create(1L, request).alreadyCreated()).isTrue();
        verify(accounts, never()).save(any());
        verify(applications, never()).save(any());
        verifyNoInteractions(audits);
    }

    @Test
    void conflictDoesNotReadApplicationOrWriteAudit() {
        activeMember();
        when(accounts.findByOwnerMemberIdAndClientRequestId(1L, request.clientRequestId()))
                .thenReturn(Optional.of(BusinessAccount.draft(1L, BusinessType.INTERIOR_PARTNER,
                        request.clientRequestId(), now)));
        assertError(ErrorCode.BUSINESS_DRAFT_REQUEST_CONFLICT);
        verify(accounts, never()).save(any());
        verifyNoInteractions(applications, audits);
    }

    @Test
    void memberMissingStopsBeforeIdempotencyLookup() {
        assertError(ErrorCode.MEMBER_NOT_FOUND);
        verifyNoInteractions(accounts, applications, audits);
    }

    @Test
    void withdrawnMemberStopsBeforeIdempotencyLookup() {
        Member member = activeMember();
        member.withdraw(now);
        assertError(ErrorCode.AUTH_MEMBER_WITHDRAWN);
        verifyNoInteractions(accounts, applications, audits);
    }

    @Test
    void missingInitialApplicationFailsWithoutRepairingOrGrantingApproval() {
        activeMember();
        var account = withId(BusinessAccount.draft(1L, request.businessType(), request.clientRequestId(), now), 10L);
        when(accounts.findByOwnerMemberIdAndClientRequestId(1L, request.clientRequestId()))
                .thenReturn(Optional.of(account));
        assertThatThrownBy(() -> service.create(1L, request)).isInstanceOf(IllegalStateException.class)
                .hasMessage("Initial business application is missing");
        verify(applications, never()).save(any());
        verifyNoInteractions(audits);
    }

    @Test
    void auditSaveFailurePropagatesToTransactionalBoundary() {
        activeMember();
        when(accounts.save(any())).thenAnswer(call -> withId(call.getArgument(0), 10L));
        when(applications.save(any())).thenAnswer(call -> withId(call.getArgument(0), 20L));
        var failure = new IllegalStateException("audit unavailable");
        when(audits.save(any())).thenThrow(failure);
        assertThatThrownBy(() -> service.create(1L, request)).isSameAs(failure);
    }

    private Member activeMember() {
        Member member = new Member("business@example.com", "unused", "business");
        when(members.findByIdForUpdate(1L)).thenReturn(Optional.of(member));
        return member;
    }

    private void assertError(ErrorCode error) {
        assertThatThrownBy(() -> service.create(1L, request)).isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(error));
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
