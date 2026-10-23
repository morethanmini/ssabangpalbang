package com.ssafy.ssabangpalbang.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 비밀번호를 받거나 메일을 보내는 공개 POST 요청에 IP별 고정 창 제한을 건다(무차별 대입 방어).
 *
 * <p>IP는 nginx가 덮어쓰는 {@code X-Real-IP}를 먼저 쓴다. {@code X-Forwarded-For}는 클라이언트가
 * 앞부분을 채워 보낼 수 있어 쓰지 않는다. Redis 장애 시에는 서비스를 막지 않도록 통과시킨다.
 */
@Slf4j
@RequiredArgsConstructor
public class PublicEndpointRateLimitFilter extends OncePerRequestFilter {

    static final int MAX_REQUESTS_PER_WINDOW = 10;
    static final Duration WINDOW = Duration.ofMinutes(1);
    private static final String KEY_PREFIX = "rate-limit:public:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    // ponytail: IP당 고정 1분 창. 창 경계에서 최대 2배까지 허용된다. 정밀 제어가 필요하면 슬라이딩 창으로.
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!HttpMethod.POST.matches(request.getMethod())
                || isWithinLimit(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        response.setStatus(ErrorCode.TOO_MANY_REQUESTS.getStatus().value());
        response.setHeader("Retry-After", String.valueOf(WINDOW.toSeconds()));
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getOutputStream(),
                ApiResponse.failure(ErrorCode.TOO_MANY_REQUESTS)
        );
    }

    private boolean isWithinLimit(HttpServletRequest request) {
        String key = KEY_PREFIX + request.getRequestURI() + ":" + clientIp(request);
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1) {
                redisTemplate.expire(key, WINDOW);
            }
            return count == null || count <= MAX_REQUESTS_PER_WINDOW;
        } catch (RuntimeException exception) {
            log.warn("공개 요청 제한 확인에 실패해 통과시킵니다. uri={}", request.getRequestURI());
            return true;
        }
    }

    /** 요청 IP. 관리자 감사 이력도 같은 기준을 쓴다. */
    public static String clientIp(HttpServletRequest request) {
        String realIp = request.getHeader("X-Real-IP");
        return realIp == null || realIp.isBlank()
                ? request.getRemoteAddr()
                : realIp.strip();
    }
}
