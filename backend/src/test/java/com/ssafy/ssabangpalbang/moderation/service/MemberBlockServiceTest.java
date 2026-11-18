package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.FollowRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MemberBlockServiceTest {

    @Mock MemberBlockRepository memberBlockRepository;
    @Mock MemberRepository memberRepository;
    @Mock FollowRepository followRepository;
    @InjectMocks MemberBlockService memberBlockService;

    @Test
    void 활성_회원을_차단하면_양방향_팔로우를_끊는다() {
        when(memberRepository.findById(2L)).thenReturn(Optional.of(member(2L)));
        when(memberBlockRepository.insertIfAbsent(1L, 2L)).thenReturn(true);

        assertThat(memberBlockService.block(1L, 2L)).isTrue();
        verify(followRepository).deleteRelation(1L, 2L);
        verify(followRepository).deleteRelation(2L, 1L);
    }

    @Test
    void 본인은_차단할_수_없다() {
        assertThatThrownBy(() -> memberBlockService.block(1L, 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_SELF_BLOCK_NOT_ALLOWED);
        verify(memberBlockRepository, never()).insertIfAbsent(any(), any());
    }

    @Test
    void 탈퇴한_회원은_없는_회원처럼_404다() {
        Member withdrawn = member(2L);
        ReflectionTestUtils.setField(withdrawn, "status", MemberStatus.WITHDRAWN);
        when(memberRepository.findById(2L)).thenReturn(Optional.of(withdrawn));

        assertThatThrownBy(() -> memberBlockService.block(1L, 2L))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        verify(memberBlockRepository, never()).insertIfAbsent(any(), any());
    }

    private Member member(Long id) {
        Member member = new Member("b@example.com", "encoded-password", "차단대상");
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }
}
