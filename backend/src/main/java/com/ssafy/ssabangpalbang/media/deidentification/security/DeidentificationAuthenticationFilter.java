package com.ssafy.ssabangpalbang.media.deidentification.security;

import com.ssafy.ssabangpalbang.media.deidentification.config.DeidentificationProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * GPU 비식별화 처리기의 Bearer 토큰을 확인한다. 꺼져 있거나 토큰이 없으면 모든
 * 요청이 인증되지 않은 상태로 남아 401이 된다.
 */
public final class DeidentificationAuthenticationFilter extends OncePerRequestFilter {

    public static final String WORKER_PRINCIPAL = "DEIDENTIFICATION_WORKER";
    private static final String BEARER_PREFIX = "Bearer ";

    private final byte[] expectedTokenHash;

    public DeidentificationAuthenticationFilter(DeidentificationProperties properties) {
        this.expectedTokenHash = !properties.enabled() || properties.token().isBlank()
                ? new byte[0]
                : sha256(properties.token());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (matches(request.getHeader(HttpHeaders.AUTHORIZATION))) {
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    WORKER_PRINCIPAL,
                    null,
                    List.of()
            ));
            SecurityContextHolder.setContext(context);
        } else {
            SecurityContextHolder.clearContext();
        }
        filterChain.doFilter(request, response);
    }

    private boolean matches(String authorization) {
        if (expectedTokenHash.length == 0
                || authorization == null
                || authorization.length() <= BEARER_PREFIX.length()
                || !authorization.regionMatches(
                        true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length()
                )) {
            return false;
        }
        String candidate = authorization.substring(BEARER_PREFIX.length()).strip();
        return !candidate.isEmpty()
                && MessageDigest.isEqual(expectedTokenHash, sha256(candidate));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", exception);
        }
    }
}
