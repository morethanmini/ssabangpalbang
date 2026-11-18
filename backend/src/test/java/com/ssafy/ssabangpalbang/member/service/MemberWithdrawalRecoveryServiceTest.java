package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawal;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalChannel;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MemberWithdrawalRecoveryServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final Instant NOW = Instant.parse("2026-10-21T06:00:00Z");

    private MemberRepository memberRepository;
    private MemberWithdrawalRepository memberWithdrawalRepository;
    private MemberWithdrawalRecoveryService service;

    @BeforeEach
    void setUp() {
        memberRepository = mock(MemberRepository.class);
        memberWithdrawalRepository = mock(MemberWithdrawalRepository.class);
        service = new MemberWithdrawalRecoveryService(
                memberRepository,
                memberWithdrawalRepository,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void 유예_기간_안에_복구를_선택하면_회원과_원장을_되돌린다() {
        Member member = withdrawnMember(NOW.minus(Duration.ofDays(3)));
        MemberWithdrawal withdrawal = pendingWithdrawal(
                NOW.minus(Duration.ofDays(3))
        );
        stubPending(withdrawal);
        when(memberRepository.findByIdForUpdate(MEMBER_ID))
                .thenReturn(Optional.of(member));

        service.restoreOrReject(MEMBER_ID, true);

        assertThat(member.getStatus()).isEqualTo(MemberStatus.ACTIVE);
        assertThat(member.getDeletedAt()).isNull();
        assertThat(withdrawal.getStatus())
                .isEqualTo(MemberWithdrawalStatus.CANCELLED);
        assertThat(withdrawal.getCancelledAt()).isEqualTo(NOW);
    }

    @Test
    void 복구를_선택하지_않으면_파기_예정_시각을_담아_유예_중임을_알린다() {
        MemberWithdrawal withdrawal = pendingWithdrawal(
                NOW.minus(Duration.ofDays(3))
        );
        stubPending(withdrawal);

        BusinessException exception = catchThrowableOfType(
                () -> service.restoreOrReject(MEMBER_ID, false),
                BusinessException.class
        );

        assertThat(exception.getErrorCode())
                .isEqualTo(ErrorCode.AUTH_MEMBER_WITHDRAWAL_PENDING);
        assertThat(exception.getData()).containsEntry(
                "purgeScheduledAt",
                OffsetDateTime.parse("2026-11-01T15:00:00+09:00")
        );
        assertThat(withdrawal.getStatus())
                .isEqualTo(MemberWithdrawalStatus.PENDING);
        verifyNoInteractions(memberRepository);
    }

    @Test
    void 파기_예정_시각이_지났으면_복구할_수_없다() {
        stubPending(pendingWithdrawal(NOW.minus(Duration.ofDays(14))));

        BusinessException exception = catchThrowableOfType(
                () -> service.restoreOrReject(MEMBER_ID, true),
                BusinessException.class
        );

        assertThat(exception.getErrorCode())
                .isEqualTo(ErrorCode.AUTH_MEMBER_WITHDRAWN);
        verifyNoInteractions(memberRepository);
    }

    @Test
    void 처리_대기_중인_원장이_없으면_탈퇴_회원으로_거절한다() {
        when(memberWithdrawalRepository.findForUpdateByMemberIdAndStatus(
                MEMBER_ID,
                MemberWithdrawalStatus.PENDING
        )).thenReturn(Optional.empty());

        BusinessException exception = catchThrowableOfType(
                () -> service.restoreOrReject(MEMBER_ID, true),
                BusinessException.class
        );

        assertThat(exception.getErrorCode())
                .isEqualTo(ErrorCode.AUTH_MEMBER_WITHDRAWN);
        verifyNoInteractions(memberRepository);
    }

    private void stubPending(MemberWithdrawal withdrawal) {
        when(memberWithdrawalRepository.findForUpdateByMemberIdAndStatus(
                MEMBER_ID,
                MemberWithdrawalStatus.PENDING
        )).thenReturn(Optional.of(withdrawal));
    }

    private MemberWithdrawal pendingWithdrawal(Instant requestedAt) {
        return MemberWithdrawal.request(
                MEMBER_ID,
                MemberWithdrawalChannel.APP,
                false,
                requestedAt
        );
    }

    private Member withdrawnMember(Instant withdrawnAt) {
        Member member = new Member(
                "member@example.com",
                "password-hash",
                "임장러"
        );
        member.withdraw(withdrawnAt);
        return member;
    }
}
