package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.config.AdminSessionProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 관리자 아이디별 연속 로그인 실패를 세고 잠근다(BE-071). 2단계 인증을 붙이기 전까지의 무차별 대입 방어다.
 * IP별 제한(PublicEndpointRateLimitFilter)과 함께 쓴다 — IP를 바꿔 가며 한 계정을 노리는 경우를 이쪽이 막는다.
 */
@Component
@RequiredArgsConstructor
public class AdminLoginFailureStore {

    private static final String KEY_PREFIX = "admin:login-failure:";

    private final StringRedisTemplate redisTemplate;
    private final AdminSessionProperties properties;

    public boolean isLocked(String loginId) {
        String count = redisTemplate.opsForValue().get(key(loginId));
        return count != null && Long.parseLong(count) >= properties.maxLoginFailures();
    }

    public void recordFailure(String loginId) {
        String key = key(loginId);
        Long count = redisTemplate.opsForValue().increment(key);
        // 첫 실패로 창을 열고, 잠기는 순간에는 잠금 시간을 처음부터 다시 센다.
        if (count != null && (count == 1 || count == properties.maxLoginFailures())) {
            redisTemplate.expire(key, properties.loginLockDuration());
        }
    }

    public void clear(String loginId) {
        redisTemplate.delete(key(loginId));
    }

    private String key(String loginId) {
        return KEY_PREFIX + loginId;
    }
}
