package com.ssafy.ssabangpalbang.businessmetrics;
import com.ssafy.ssabangpalbang.metrics.MetricsPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor
public class PerformanceExpiryScheduler {
    private final BusinessPerformanceService service;private final MetricsPolicy policy;
    @Scheduled(fixedDelayString="${app.business-metrics.expiry-delay-ms:3600000}")
    public void expire(){if(policy.cleanupEnabled())service.expire();}
}
