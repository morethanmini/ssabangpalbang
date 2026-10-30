package com.ssafy.ssabangpalbang.metrics;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor
public class MetricsExpiryScheduler {
    private final ServiceMetricsService service;
    @Scheduled(fixedDelayString="${app.metrics.expiry-delay-ms:3600000}")
    public void expire(){service.expire();}
}
