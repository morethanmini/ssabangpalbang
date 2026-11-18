package com.ssafy.ssabangpalbang.global.redis;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lua 스크립트는 목으로 확인할 수 없어 로컬 Redis에 실제로 돌린다.
 * {@code infra/.env.local}을 source한 뒤 {@code RUN_LOCAL_INFRA_TESTS=true}로 실행한다.
 */
@EnabledIfEnvironmentVariable(
        named = "RUN_LOCAL_INFRA_TESTS",
        matches = "true"
)
class ExpiringCounterLocalRedisTest {

    private static final String KEY = "ssabangpalbang:test:expiring-counter";
    private static final Duration TTL = Duration.ofMinutes(1);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;

    @BeforeAll
    static void connect() {
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(
                System.getenv().getOrDefault("REDIS_HOST", "localhost"),
                Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6379"))
        );
        configuration.setPassword(System.getenv().getOrDefault("REDIS_PASSWORD", "ssabang_local_password"));
        connectionFactory = new LettuceConnectionFactory(configuration);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
    }

    @AfterAll
    static void disconnect() {
        connectionFactory.destroy();
    }

    @AfterEach
    void tearDown() {
        redisTemplate.delete(KEY);
    }

    @Test
    void 첫_증가에_만료를_걸고_이후_증가는_만료를_늘리지_않는다() {
        assertThat(ExpiringCounter.increment(redisTemplate, KEY, TTL)).isEqualTo(1);
        assertThat(ttlMillis()).isBetween(1L, TTL.toMillis());

        redisTemplate.expire(KEY, Duration.ofSeconds(5));
        assertThat(ExpiringCounter.increment(redisTemplate, KEY, TTL)).isEqualTo(2);
        assertThat(ttlMillis()).isBetween(1L, 5_000L);
    }

    @Test
    void 만료_없이_남은_키는_다음_증가에서_만료가_걸린다() {
        redisTemplate.opsForValue().set(KEY, "5");
        assertThat(ttlMillis()).isEqualTo(-1L);

        assertThat(ExpiringCounter.increment(redisTemplate, KEY, TTL)).isEqualTo(6);
        assertThat(ttlMillis()).isBetween(1L, TTL.toMillis());
    }

    @Test
    void 지정한_횟수에_닿으면_만료를_처음부터_다시_건다() {
        ExpiringCounter.increment(redisTemplate, KEY, TTL, 3);
        redisTemplate.expire(KEY, Duration.ofSeconds(5));
        ExpiringCounter.increment(redisTemplate, KEY, TTL, 3);
        assertThat(ttlMillis()).isBetween(1L, 5_000L);

        assertThat(ExpiringCounter.increment(redisTemplate, KEY, TTL, 3)).isEqualTo(3);
        assertThat(ttlMillis()).isGreaterThan(5_000L);
    }

    private long ttlMillis() {
        Long ttl = redisTemplate.getExpire(KEY, TimeUnit.MILLISECONDS);
        return ttl == null ? -2L : ttl;
    }
}
