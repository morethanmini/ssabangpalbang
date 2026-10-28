package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawal;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalChannel;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import com.ssafy.ssabangpalbang.study.service.StudyCancelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MemberDataPurgeServiceTest {

    private static final Long WITHDRAWAL_ID = 7L;
    private static final Long MEMBER_ID = 1L;
    private static final Instant NOW = Instant.parse("2026-10-21T06:00:00Z");

    private MemberWithdrawalRepository memberWithdrawalRepository;
    private MemberRepository memberRepository;
    private MemberDataPurgeRepository memberDataPurgeRepository;
    private StudyCancelService studyCancelService;
    private RefreshTokenStore refreshTokenStore;
    private MemberDataPurgeService service;

    @BeforeEach
    void setUp() {
        memberWithdrawalRepository = mock(MemberWithdrawalRepository.class);
        memberRepository = mock(MemberRepository.class);
        memberDataPurgeRepository = mock(MemberDataPurgeRepository.class);
        studyCancelService = mock(StudyCancelService.class);
        refreshTokenStore = mock(RefreshTokenStore.class);
        service = new MemberDataPurgeService(
                memberWithdrawalRepository,
                memberRepository,
                memberDataPurgeRepository,
                studyCancelService,
                refreshTokenStore,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void 유예가_끝난_회원의_개인정보를_지우고_식별정보를_익명화한다() {
        Member member = withdrawnMember();
        MemberWithdrawal withdrawal = withdrawal(false, Duration.ofDays(14));
        stub(withdrawal, member);

        boolean purged = service.purge(WITHDRAWAL_ID);

        assertThat(purged).isTrue();
        verify(studyCancelService).cancelLeaderStudiesOfPurgedMember(MEMBER_ID, NOW);
        verify(memberDataPurgeRepository).deletePersonalData(MEMBER_ID, NOW);
        verify(memberDataPurgeRepository, never())
                .softDeleteContents(anyLong(), any());
        verify(refreshTokenStore).revokeAll(MEMBER_ID);

        assertThat(member.getStatus()).isEqualTo(MemberStatus.WITHDRAWN);
        assertThat(member.getEmail())
                .startsWith("withdrawn-")
                .endsWith("@deleted.invalid")
                .doesNotContain("member@example.com");
        assertThat(member.getNickname())
                .startsWith("탈퇴회원#")
                .hasSizeLessThanOrEqualTo(50);
        assertThat(member.getPasswordHash()).isNull();
        assertThat(member.getAgeGroup()).isNull();
        assertThat(member.isAdNotificationAgreed()).isFalse();

        assertThat(withdrawal.getStatus())
                .isEqualTo(MemberWithdrawalStatus.COMPLETED);
        assertThat(withdrawal.getCompletedAt()).isEqualTo(NOW);
    }

    @Test
    void 스터디장으로_있는_스터디에서_임장이_진행_중이면_이번엔_파기하지_않는다() {
        Member member = withdrawnMember();
        MemberWithdrawal withdrawal = withdrawal(false, Duration.ofDays(14));
        stub(withdrawal, member);
        when(studyCancelService.hasFieldVisitInProgress(MEMBER_ID)).thenReturn(true);

        assertThat(service.purge(WITHDRAWAL_ID)).isFalse();

        verify(studyCancelService, never()).cancelLeaderStudiesOfPurgedMember(anyLong(), any());
        verifyNoInteractions(memberDataPurgeRepository, refreshTokenStore);
        assertThat(withdrawal.getStatus()).isNotEqualTo(MemberWithdrawalStatus.COMPLETED);
    }

    @Test
    void 글_삭제를_선택했으면_게시글과_댓글도_지운다() {
        stub(withdrawal(true, Duration.ofDays(14)), withdrawnMember());

        service.purge(WITHDRAWAL_ID);

        verify(memberDataPurgeRepository).softDeleteContents(MEMBER_ID, NOW);
    }

    @Test
    void 파기_예정_시각_전이면_아무것도_하지_않는다() {
        when(memberWithdrawalRepository
                .findPendingByIdForUpdateSkipLocked(WITHDRAWAL_ID))
                .thenReturn(Optional.of(
                        withdrawal(false, Duration.ofDays(13))
                ));

        assertThat(service.purge(WITHDRAWAL_ID)).isFalse();
        verifyNoInteractions(
                memberRepository,
                memberDataPurgeRepository,
                studyCancelService,
                refreshTokenStore
        );
    }

    @Test
    void 이미_처리됐거나_다른_서버가_잡은_요청은_건너뛴다() {
        when(memberWithdrawalRepository
                .findPendingByIdForUpdateSkipLocked(WITHDRAWAL_ID))
                .thenReturn(Optional.empty());

        assertThat(service.purge(WITHDRAWAL_ID)).isFalse();
        verifyNoInteractions(
                memberRepository,
                memberDataPurgeRepository,
                studyCancelService,
                refreshTokenStore
        );
    }

    @Test
    void 탈퇴_상태가_아닌_회원은_파기하지_않는다() {
        Member activeMember = new Member(
                "member@example.com",
                "password-hash",
                "임장러"
        );
        stub(withdrawal(false, Duration.ofDays(14)), activeMember);

        assertThatThrownBy(() -> service.purge(WITHDRAWAL_ID))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(memberDataPurgeRepository, studyCancelService, refreshTokenStore);
        assertThat(activeMember.getEmail()).isEqualTo("member@example.com");
    }

    private void stub(MemberWithdrawal withdrawal, Member member) {
        when(memberWithdrawalRepository
                .findPendingByIdForUpdateSkipLocked(WITHDRAWAL_ID))
                .thenReturn(Optional.of(withdrawal));
        when(memberRepository.findByIdForUpdate(MEMBER_ID))
                .thenReturn(Optional.of(member));
    }

    private MemberWithdrawal withdrawal(
            boolean deleteContents,
            Duration requestedAgo
    ) {
        return MemberWithdrawal.request(
                MEMBER_ID,
                MemberWithdrawalChannel.APP,
                deleteContents,
                NOW.minus(requestedAgo)
        );
    }

    private Member withdrawnMember() {
        Member member = new Member(
                "member@example.com",
                "password-hash",
                "임장러"
        );
        member.withdraw(NOW.minus(Duration.ofDays(14)));
        return member;
    }
}
