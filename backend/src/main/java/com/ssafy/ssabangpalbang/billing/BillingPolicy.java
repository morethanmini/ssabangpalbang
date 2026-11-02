package com.ssafy.ssabangpalbang.billing;

import org.springframework.boot.context.properties.*;
import org.springframework.context.annotation.Configuration;

@ConfigurationProperties("app.billing")
public record BillingPolicy(boolean enabled) {
    @Configuration(proxyBeanMethods=false) @EnableConfigurationProperties(BillingPolicy.class)
    public static class Registration {}
}
