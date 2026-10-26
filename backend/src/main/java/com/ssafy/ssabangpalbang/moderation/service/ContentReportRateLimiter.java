package com.ssafy.ssabangpalbang.moderation.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * BE-020 회원당 신고 횟수 제한. 공개 인증 요청 제한(PublicEndpointRateLimitFilter)과 같은
 * Redis 고정 창 방식이고, Redis 장애 시에는 신고를 막지 않도록 통과시킨다.
 */
@Slf4j
@Component
public class ContentReportRateLimiter {

    static final Duration WINDOW = Duration.ofHours(1);
    private static final String KEY_PREFIX = "rate-limit:content-report:";

    private final StringRedisTemplate redisTemplate;
    private final int maxPerWindow;

    public ContentReportRateLimiter(
            StringRedisTemplate redisTemplate,
            @Value("${ssabangpalbang.content-report.max-per-hour:20}") int maxPerWindow
    ) {
        this.redisTemplate = redisTemplate;
        this.maxPerWindow = maxPerWindow;
    }

    // ponytail: 회원당 고정 1시간 창. 창 경계에서 최대 2배까지 허용된다. 남용이 보이면 슬라이딩 창으로.
    public boolean tryAcquire(Long memberId) {
        String key = KEY_PREFIX + memberId;
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1) {
                redisTemplate.expire(key, WINDOW);
            }
            return count == null || count <= maxPerWindow;
        } catch (RuntimeException exception) {
            log.warn("신고 횟수 제한 확인에 실패해 통과시킵니다. memberId={}", memberId);
            return true;
        }
    }
}
