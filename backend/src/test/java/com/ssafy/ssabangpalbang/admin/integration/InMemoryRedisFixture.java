package com.ssafy.ssabangpalbang.admin.integration;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Replaces only Redis transport, preserving the real session/failure-store algorithms and TTL. */
final class InMemoryRedisFixture {
    private record Entry(String value, Instant expiresAt) {}
    private final ConcurrentHashMap<String,Entry> entries = new ConcurrentHashMap<>();
    private final StringRedisTemplate template;
    private final Clock clock;
    InMemoryRedisFixture(StringRedisTemplate template,Clock clock) { this.template=template;this.clock=clock; }
    void reset() { entries.clear(); }
    @SuppressWarnings("unchecked")
    void install() {
        ValueOperations<String,String> values=mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(values);
        doAnswer(a->{entries.put(a.getArgument(0),new Entry(a.getArgument(1),clock.instant().plus(a.getArgument(2,Duration.class))));return null;})
                .when(values).set(anyString(),anyString(),any(Duration.class));
        when(values.get(anyString())).thenAnswer(a->{var entry=live(a.getArgument(0));return entry==null?null:entry.value();});
        when(values.increment(anyString())).thenAnswer(a->{String key=a.getArgument(0);var old=live(key);
            long next=old==null?1:Long.parseLong(old.value())+1;
            entries.put(key,new Entry(Long.toString(next),old==null?Instant.MAX:old.expiresAt()));return next;});
        when(template.expire(anyString(),any(Duration.class))).thenAnswer(a->{String key=a.getArgument(0);var old=live(key);
            if(old==null)return false;entries.put(key,new Entry(old.value(),clock.instant().plus(a.getArgument(1,Duration.class))));return true;});
        when(template.delete(anyString())).thenAnswer(a->entries.remove(a.getArgument(0,String.class))!=null);
    }
    private Entry live(String key) {
        var entry=entries.get(key);
        if(entry!=null&&!entry.expiresAt().isAfter(clock.instant())) {entries.remove(key,entry);return null;}
        return entry;
    }
}
