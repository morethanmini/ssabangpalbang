package com.ssafy.ssabangpalbang.batch.web;

import com.ssafy.ssabangpalbang.batch.BatchRunProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * {@code /internal/v1/batch/**} 내부 Token 인증(S15P31F104-163). 리포트 내부 API 필터와 같은 방식이다.
 * {@code Authorization: Bearer {BATCH_INTERNAL_TOKEN}}만 허용하고 사용자 Access Token(JWT)은 검증하지 않는다.
 * 설정 Token이 비어 있으면 모든 요청을 인증하지 않는다(기동은 막지 않고 경고 로그를 한 번 남긴다).
 * Token 값과 Authorization 헤더는 로그에 남기지 않는다.
 */
public final class BatchInternalAuthenticationFilter extends OncePerRequestFilter {

    static final String PRINCIPAL = "batch-internal";

    private static final Logger log = LoggerFactory.getLogger(BatchInternalAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final byte[] expectedTokenHash;

    public BatchInternalAuthenticationFilter(BatchRunProperties properties) {
        if (properties.hasInternalToken()) {
            this.expectedTokenHash = sha256(properties.internalToken());
        } else {
            this.expectedTokenHash = new byte[0];
            log.warn("[batch-internal] BATCH_INTERNAL_TOKEN이 비어 있어 내부 배치 API(/internal/v1/batch/**) 요청을 모두 거절합니다.");
        }
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (matches(request.getHeader(HttpHeaders.AUTHORIZATION))) {
            UsernamePasswordAuthenticationToken authentication =
                    UsernamePasswordAuthenticationToken.authenticated(PRINCIPAL, null, List.of());
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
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
                || !authorization.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return false;
        }
        String candidate = authorization.substring(BEARER_PREFIX.length()).strip();
        return !candidate.isEmpty() && MessageDigest.isEqual(expectedTokenHash, sha256(candidate));
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", exception);
        }
    }
}
