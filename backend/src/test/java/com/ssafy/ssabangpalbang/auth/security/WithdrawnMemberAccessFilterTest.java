package com.ssafy.ssabangpalbang.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WithdrawnMemberAccessFilterTest {

    private MemberRepository memberRepository;
    private WithdrawnMemberAccessFilter filter;

    @BeforeEach
    void setUp() {
        memberRepository = mock(MemberRepository.class);
        filter = new WithdrawnMemberAccessFilter(
                memberRepository,
                new JwtAuthenticationEntryPoint(
                        new ObjectMapper().findAndRegisterModules()
                )
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 활성_회원의_요청은_그대로_통과한다() throws Exception {
        authenticate(1L);
        when(memberRepository.existsByIdAndStatusAndDeletedAtIsNull(
                1L,
                MemberStatus.ACTIVE
        )).thenReturn(true);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void 탈퇴한_회원의_토큰은_403으로_막는다() throws Exception {
        authenticate(1L);
        when(memberRepository.existsByIdAndStatusAndDeletedAtIsNull(
                1L,
                MemberStatus.ACTIVE
        )).thenReturn(false);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString())
                .contains("AUTH_MEMBER_WITHDRAWN");
        assertThat(SecurityContextHolder.getContext().getAuthentication())
                .isNull();
    }

    @Test
    void 인증되지_않은_요청은_회원을_조회하지_않는다() throws Exception {
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(
                new MockHttpServletRequest(),
                new MockHttpServletResponse(),
                chain
        );

        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(memberRepository);
    }

    private void authenticate(Long memberId) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        new AuthenticatedMember(memberId),
                        null,
                        List.of()
                )
        );
    }
}
