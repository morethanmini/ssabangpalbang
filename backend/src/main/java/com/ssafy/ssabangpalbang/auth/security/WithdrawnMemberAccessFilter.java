package com.ssafy.ssabangpalbang.auth.security;

import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 탈퇴한 회원의 Access Token을 막는다. 토큰은 탈퇴 후에도 만료(30분)까지 서명이 유효하고,
 * 서비스마다 회원 상태를 다시 보지 않는 곳이 있어 인증 직후 한 곳에서 확인한다.
 *
 * <p>Spring Security 필터 체인 안에서 인증이 끝난 뒤에 실행되도록 체인 바로 뒤 순서로 등록한다.
 */
@RequiredArgsConstructor
public class WithdrawnMemberAccessFilter extends OncePerRequestFilter {

    private final MemberRepository memberRepository;
    private final JwtAuthenticationEntryPoint authenticationEntryPoint;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof AuthenticatedMember member
                && !memberRepository.existsByIdAndStatusAndDeletedAtIsNull(
                        member.memberId(),
                        MemberStatus.ACTIVE
                )) {
            SecurityContextHolder.clearContext();
            authenticationEntryPoint.commence(
                    request,
                    response,
                    new JwtAuthenticationException(ErrorCode.AUTH_MEMBER_WITHDRAWN)
            );
            return;
        }
        filterChain.doFilter(request, response);
    }
}
