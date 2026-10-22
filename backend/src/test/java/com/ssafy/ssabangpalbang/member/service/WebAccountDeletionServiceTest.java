package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawal;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalChannel;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalStatus;
import com.ssafy.ssabangpalbang.member.dto.response.MemberWithdrawalResponse;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WebAccountDeletionServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-22T01:00:00Z");

    private MemberRepository memberRepository;
    private MemberWithdrawalRepository memberWithdrawalRepository;
    private MemberWithdrawalService memberWithdrawalService;
    private PasswordEncoder passwordEncoder;
    private WebAccountDeletionService service;

    @BeforeEach
    void setUp() {
        memberRepository = mock(MemberRepository.class);
        memberWithdrawalRepository = mock(MemberWithdrawalRepository.class);
        memberWithdrawalService = mock(MemberWithdrawalService.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new WebAccountDeletionService(
                memberRepository,
                memberWithdrawalRepository,
                memberWithdrawalService,
                passwordEncoder
        );
    }

    @Test
    void 이메일과_비밀번호가_맞으면_웹_경로로_탈퇴를_접수한다() {
        Member member = member("encoded");
        stubMember(member);
        when(passwordEncoder.matches("Ssafy1234", "encoded")).thenReturn(true);
        when(memberWithdrawalService.requestWithdrawal(
                1L,
                MemberWithdrawalChannel.WEB,
                true
        )).thenReturn(MemberWithdrawalResponse.of(
                1L,
                NOW,
                NOW.plus(MemberWithdrawal.GRACE_PERIOD)
        ));

        WebAccountDeletionService.Result result = service.request(
                " Dain@Example.COM ",
                "Ssafy1234",
                "회원탈퇴",
                true
        );

        assertThat(result.alreadyRequested()).isFalse();
        assertThat(result.purgeScheduledAt().toInstant())
                .isEqualTo(NOW.plus(MemberWithdrawal.GRACE_PERIOD));
    }

    @Test
    void 비밀번호가_틀리면_계정_존재를_드러내지_않고_거절한다() {
        stubMember(member("encoded"));
        when(passwordEncoder.matches("wrong", "encoded")).thenReturn(false);

        assertErrorCode(
                () -> service.request("dain@example.com", "wrong", "회원탈퇴", false),
                ErrorCode.AUTH_LOGIN_FAILED
        );
        verify(memberWithdrawalService, never())
                .requestWithdrawal(anyLong(), any(), anyBoolean());
    }

    @Test
    void 소셜_전용_계정도_같은_오류로_거절한다() {
        stubMember(member(null));

        assertErrorCode(
                () -> service.request("dain@example.com", "any", "회원탈퇴", false),
                ErrorCode.AUTH_LOGIN_FAILED
        );
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void 확인_문구가_틀리면_회원을_조회하지_않는다() {
        doThrow(new BusinessException(
                ErrorCode.MEMBER_WITHDRAW_CONFIRMATION_INVALID
        )).when(memberWithdrawalService).validateConfirmationText("탈퇴");

        assertErrorCode(
                () -> service.request("dain@example.com", "Ssafy1234", "탈퇴", false),
                ErrorCode.MEMBER_WITHDRAW_CONFIRMATION_INVALID
        );
        verifyNoInteractions(memberRepository, passwordEncoder);
    }

    @Test
    void 이미_유예_중이면_새로_접수하지_않고_처리_상태를_알려준다() {
        Member member = member("encoded");
        member.withdraw(NOW);
        stubMember(member);
        when(passwordEncoder.matches("Ssafy1234", "encoded")).thenReturn(true);
        when(memberWithdrawalRepository.findForUpdateByMemberIdAndStatus(
                1L,
                MemberWithdrawalStatus.PENDING
        )).thenReturn(Optional.of(MemberWithdrawal.request(
                1L,
                MemberWithdrawalChannel.APP,
                false,
                NOW
        )));

        WebAccountDeletionService.Result result = service.request(
                "dain@example.com",
                "Ssafy1234",
                "회원탈퇴",
                false
        );

        assertThat(result.alreadyRequested()).isTrue();
        assertThat(result.purgeScheduledAt().toInstant())
                .isEqualTo(NOW.plus(MemberWithdrawal.GRACE_PERIOD));
        verify(memberWithdrawalService, never())
                .requestWithdrawal(anyLong(), any(), anyBoolean());
    }

    @Test
    void 유예_원장이_없는_탈퇴_회원은_이미_탈퇴로_거절한다() {
        Member member = member("encoded");
        member.withdraw(NOW);
        stubMember(member);
        when(passwordEncoder.matches("Ssafy1234", "encoded")).thenReturn(true);
        when(memberWithdrawalRepository.findForUpdateByMemberIdAndStatus(
                1L,
                MemberWithdrawalStatus.PENDING
        )).thenReturn(Optional.empty());

        assertErrorCode(
                () -> service.request("dain@example.com", "Ssafy1234", "회원탈퇴", false),
                ErrorCode.MEMBER_ALREADY_WITHDRAWN
        );
    }

    private void stubMember(Member member) {
        when(memberRepository.findByEmail("dain@example.com"))
                .thenReturn(Optional.of(member));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
    }

    private Member member(String passwordHash) {
        Member member = new Member("dain@example.com", passwordHash, "루돌푸");
        ReflectionTestUtils.setField(member, "id", 1L);
        return member;
    }

    private void assertErrorCode(Runnable call, ErrorCode expected) {
        BusinessException exception = catchThrowableOfType(
                call::run,
                BusinessException.class
        );
        assertThat(exception.getErrorCode()).isEqualTo(expected);
    }
}
