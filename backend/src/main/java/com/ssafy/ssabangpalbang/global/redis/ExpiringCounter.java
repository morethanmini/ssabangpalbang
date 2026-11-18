package com.ssafy.ssabangpalbang.global.redis;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

/**
 * 만료 시간이 있는 Redis 카운터. INCR과 만료 설정을 Lua 스크립트 하나로 한 번에 처리한다.
 *
 * <p>INCR과 EXPIRE를 따로 보내면 두 명령 사이에서 서버가 죽거나 Redis 오류가 났을 때 만료 없는 키가
 * 남아, 횟수 제한이 풀리지 않고 그 사용자·IP를 계속 막는다. 이미 그렇게 남은 키도 다음 증가 때
 * 만료를 걸어 스스로 풀리게 한다.</p>
 */
public final class ExpiringCounter {

    private static final RedisScript<Long> INCREMENT_SCRIPT = RedisScript.of(
            """
                    local count = redis.call('INCR', KEYS[1])
                    if count == 1 or count == tonumber(ARGV[2]) or redis.call('PTTL', KEYS[1]) == -1 then
                        redis.call('PEXPIRE', KEYS[1], ARGV[1])
                    end
                    return count
                    """,
            Long.class
    );

    private ExpiringCounter() {
    }

    /** 키를 1 올린다. 첫 증가(창 시작) 때 {@code ttl}을 건다. 결과가 없으면 0. */
    public static long increment(StringRedisTemplate redisTemplate, String key, Duration ttl) {
        return increment(redisTemplate, key, ttl, 0);
    }

    /** {@code rearmAt}번째 증가 때도 {@code ttl}을 처음부터 다시 건다(잠기는 순간부터 잠금 시간을 세는 용도). */
    public static long increment(StringRedisTemplate redisTemplate, String key, Duration ttl, long rearmAt) {
        Long count = redisTemplate.execute(
                INCREMENT_SCRIPT,
                List.of(key),
                String.valueOf(ttl.toMillis()),
                String.valueOf(rearmAt)
        );
        return count == null ? 0L : count;
    }
}
