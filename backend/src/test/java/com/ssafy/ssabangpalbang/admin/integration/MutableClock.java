package com.ssafy.ssabangpalbang.admin.integration;

import java.time.*;
import java.util.concurrent.atomic.AtomicReference;

final class MutableClock extends Clock {
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-10-23T03:00:00Z"));
    void reset() { now.set(Instant.parse("2026-10-23T03:00:00Z")); }
    void advance(Duration duration) { now.updateAndGet(t -> t.plus(duration)); }
    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant(),zone); }
    @Override public Instant instant() { return now.get(); }
}
