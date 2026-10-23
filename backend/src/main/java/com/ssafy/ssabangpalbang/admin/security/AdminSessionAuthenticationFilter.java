package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

import java.io.IOException;

/**
 * 관리자 세션 쿠키로 관리자를 인증한다(BE-071). 앱의 Bearer 토큰은 보지 않는다.
 *
 * <p>관리자 상태·권한은 요청마다 DB에서 다시 읽는다. 그래서 계정 정지·권한 회수가 다음 요청부터 바로 반영된다.
 * 세션이 없거나 만료·정지면 인증하지 않고 넘기고, 보안 체인이 401로 응답한다.
 */
@RequiredArgsConstructor
public class AdminSessionAuthenticationFilter extends OncePerRequestFilter {

    public static final String SESSION_COOKIE_NAME = "SSBP_ADMIN_SESSION";

    private final AdminSessionStore sessionStore;
    private final AdminAccountRepository adminAccountRepository;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Cookie cookie = WebUtils.getCookie(request, SESSION_COOKIE_NAME);
        if (cookie != null && !cookie.getValue().isBlank()) {
            sessionStore.touch(cookie.getValue())
                    .flatMap(adminAccountRepository::findById)
                    .filter(AdminAccount::isActive)
                    .ifPresent(this::authenticate);
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(AdminAccount account) {
        AdminPrincipal principal = AdminPrincipal.from(account);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        principal,
                        null,
                        principal.permissions().stream()
                                .map(permission -> new SimpleGrantedAuthority(permission.authority()))
                                .toList()
                )
        );
    }
}
