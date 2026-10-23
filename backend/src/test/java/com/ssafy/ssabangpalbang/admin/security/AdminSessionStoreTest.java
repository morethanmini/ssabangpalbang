package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.config.AdminSessionProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminSessionStoreTest {

    private static final Instant ISSUED_AT = Instant.parse("2026-10-23T00:00:00Z");
    private static final AdminSessionProperties PROPERTIES = new AdminSessionProperties(
            Duration.ofMinutes(30),
            Duration.ofHours(8),
            5,
            Duration.ofMinutes(15)
    );

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void 세션_ID_원문_대신_해시를_키로_무활동_만료와_함께_저장한다() {
        String token = storeAt(ISSUED_AT).create(7L);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(
                keyCaptor.capture(),
                eq("7:" + ISSUED_AT.toEpochMilli()),
                eq(Duration.ofMinutes(30))
        );
        assertThat(token).hasSizeGreaterThanOrEqualTo(43);
        assertThat(keyCaptor.getValue())
                .startsWith("admin:session:")
                .doesNotContain(token)
                .matches("admin:session:[0-9a-f]{64}");
    }

    @Test
    void 요청이_오면_무활동_만료를_다시_30분으로_늘린다() {
        when(valueOperations.get(anyString())).thenReturn("7:" + ISSUED_AT.toEpochMilli());

        assertThat(storeAt(ISSUED_AT.plus(Duration.ofHours(1))).touch("token")).contains(7L);

        verify(redisTemplate).expire(anyString(), eq(Duration.ofMinutes(30)));
    }

    @Test
    void 최대_유효기간이_30분보다_적게_남으면_그만큼만_늘린다() {
        when(valueOperations.get(anyString())).thenReturn("7:" + ISSUED_AT.toEpochMilli());

        assertThat(storeAt(ISSUED_AT.plus(Duration.ofHours(7).plusMinutes(50))).touch("token"))
                .contains(7L);

        verify(redisTemplate).expire(anyString(), eq(Duration.ofMinutes(10)));
    }

    @Test
    void 최대_유효기간이_지나면_요청이_계속돼도_세션을_지운다() {
        when(valueOperations.get(anyString())).thenReturn("7:" + ISSUED_AT.toEpochMilli());

        assertThat(storeAt(ISSUED_AT.plus(Duration.ofHours(8))).touch("token")).isEmpty();

        verify(redisTemplate).delete(anyString());
        verify(redisTemplate, never()).expire(anyString(), eq(Duration.ofMinutes(30)));
    }

    @Test
    void Redis에_없는_세션은_무효다() {
        when(valueOperations.get(anyString())).thenReturn(null);

        assertThat(storeAt(ISSUED_AT).touch("token")).isEmpty();
    }

    private AdminSessionStore storeAt(Instant now) {
        return new AdminSessionStore(redisTemplate, PROPERTIES, Clock.fixed(now, ZoneOffset.UTC));
    }
}
