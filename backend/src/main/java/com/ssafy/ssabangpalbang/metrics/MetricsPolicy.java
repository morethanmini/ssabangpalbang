package com.ssafy.ssabangpalbang.metrics;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@ConfigurationProperties("app.metrics")
public record MetricsPolicy(boolean enabled, int retentionDays, String consentVersion,boolean cleanupEnabled) {
    public boolean ready() { return enabled && cleanupEnabled && retentionDays>0 && retentionDays<=365
            && consentVersion!=null && !consentVersion.isBlank() && consentVersion.length()<=100; }
    @Configuration(proxyBeanMethods=false)
    @EnableConfigurationProperties(MetricsPolicy.class)
    public static class Registration {}
}
