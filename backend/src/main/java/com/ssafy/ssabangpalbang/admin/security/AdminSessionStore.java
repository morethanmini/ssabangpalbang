package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.config.AdminSessionProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * 관리자 웹 세션을 Redis에 둔다(BE-071). 쿠키에는 무작위 세션 ID만 담고, Redis 키에는 그 해시를 쓴다.
 *
 * <p>값은 {@code 관리자ID:발급시각(ms)}. 요청이 올 때마다 무활동 만료를 연장하되 최대 유효기간은 넘기지 않는다.
 * 로그아웃은 키를 지워 같은 쿠키를 다시 써도 바로 거부된다.
 */
@Component
@RequiredArgsConstructor
public class AdminSessionStore {

    private static final String KEY_PREFIX = "admin:session:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final AdminSessionProperties properties;
    private final Clock clock;

    public String create(Long adminId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redisTemplate.opsForValue().set(
                key(token),
                adminId + ":" + clock.millis(),
                properties.idleTimeout()
        );
        return token;
    }

    /** 살아 있는 세션이면 관리자 ID를 돌려주고 만료 시각을 늦춘다. */
    public Optional<Long> touch(String token) {
        String key = key(token);
        String value = redisTemplate.opsForValue().get(key);
        if (value == null) {
            return Optional.empty();
        }

        int separator = value.indexOf(':');
        long issuedAt = Long.parseLong(value.substring(separator + 1));
        Duration untilAbsoluteExpiry = Duration.ofMillis(
                issuedAt + properties.absoluteTimeout().toMillis() - clock.millis()
        );
        if (untilAbsoluteExpiry.isNegative() || untilAbsoluteExpiry.isZero()) {
            redisTemplate.delete(key);
            return Optional.empty();
        }

        Duration idleTimeout = properties.idleTimeout();
        redisTemplate.expire(
                key,
                untilAbsoluteExpiry.compareTo(idleTimeout) < 0 ? untilAbsoluteExpiry : idleTimeout
        );
        return Optional.of(Long.parseLong(value.substring(0, separator)));
    }

    public void delete(String token) {
        redisTemplate.delete(key(token));
    }

    private String key(String token) {
        return KEY_PREFIX + sha256(token);
    }

    private String sha256(String value) {
        try {
            byte[] hashed = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 알고리즘을 사용할 수 없습니다.",
                    exception
            );
        }
    }
}
