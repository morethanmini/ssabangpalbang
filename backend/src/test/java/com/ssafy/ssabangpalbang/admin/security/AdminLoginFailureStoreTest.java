package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.config.AdminSessionProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminLoginFailureStoreTest {

    private static final String KEY = "admin:login-failure:admin";

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private AdminLoginFailureStore store;

    @BeforeEach
    void setUp() {
        store = new AdminLoginFailureStore(
                redisTemplate,
                new AdminSessionProperties(Duration.ofMinutes(30), Duration.ofHours(8), 5, Duration.ofMinutes(15))
        );
    }

    @Test
    void 연속_5번_실패하면_잠기고_4번까지는_잠기지_않는다() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(KEY)).thenReturn("4", "5");

        assertThat(store.isLocked("admin")).isFalse();
        assertThat(store.isLocked("admin")).isTrue();
    }

    @Test
    void 실패를_세면서_잠기는_횟수에_잠금_시간을_다시_걸도록_넘긴다() {
        store.recordFailure("admin");

        // 첫 실패와 5번째(잠기는 순간)에 15분을 다시 거는 판단은 Lua(ExpiringCounterLocalRedisTest)가 한다.
        verify(redisTemplate).execute(
                ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(KEY)), eq("900000"), eq("5")
        );
        verify(redisTemplate, never()).delete(anyString());
    }
}
