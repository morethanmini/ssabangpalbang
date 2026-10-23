package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.config.AdminSessionProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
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
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        store = new AdminLoginFailureStore(
                redisTemplate,
                new AdminSessionProperties(Duration.ofMinutes(30), Duration.ofHours(8), 5, Duration.ofMinutes(15))
        );
    }

    @Test
    void 연속_5번_실패하면_잠기고_4번까지는_잠기지_않는다() {
        when(valueOperations.get(KEY)).thenReturn("4", "5");

        assertThat(store.isLocked("admin")).isFalse();
        assertThat(store.isLocked("admin")).isTrue();
    }

    @Test
    void 첫_실패와_잠기는_순간에만_잠금_시간을_새로_건다() {
        when(valueOperations.increment(KEY)).thenReturn(1L);
        store.recordFailure("admin");
        verify(redisTemplate).expire(KEY, Duration.ofMinutes(15));

        when(valueOperations.increment(KEY)).thenReturn(3L);
        store.recordFailure("admin");

        when(valueOperations.increment(KEY)).thenReturn(5L);
        store.recordFailure("admin");

        verify(redisTemplate, org.mockito.Mockito.times(2)).expire(KEY, Duration.ofMinutes(15));
        verify(redisTemplate, never()).delete(anyString());
    }
}
