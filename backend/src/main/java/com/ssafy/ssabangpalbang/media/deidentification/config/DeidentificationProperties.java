package com.ssafy.ssabangpalbang.media.deidentification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * AI-002 GPU 비식별화 처리기용 내부 작업 창구 설정이다.
 *
 * <p>GPU 서버는 EC2로 들어오는 연결을 받을 수 없어, 주기적으로 이 창구를 폴링해
 * 작업을 맡아 간다. {@code enabled=false}(기본)이면 창구가 모든 요청을 거절한다.</p>
 */
@ConfigurationProperties(prefix = "ssabangpalbang.deidentification")
public record DeidentificationProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String token,
        @DefaultValue("10m") Duration leaseDuration,
        @DefaultValue("3") int maxAttempts
) {

    private static final int MINIMUM_TOKEN_LENGTH = 32;

    public DeidentificationProperties {
        token = token == null ? "" : token.strip();
        if (leaseDuration == null
                || leaseDuration.compareTo(Duration.ofMinutes(1)) < 0) {
            throw new IllegalArgumentException(
                    "deidentification lease-duration must be at least 1 minute"
            );
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException(
                    "deidentification max-attempts must be at least 1"
            );
        }
        if (enabled && token.length() < MINIMUM_TOKEN_LENGTH) {
            throw new IllegalArgumentException(
                    "DEIDENTIFICATION_INTERNAL_TOKEN must be at least "
                            + MINIMUM_TOKEN_LENGTH + " characters when enabled"
            );
        }
    }

    @Override
    public String toString() {
        return "DeidentificationProperties[enabled=" + enabled
                + ", token=[REDACTED], leaseDuration=" + leaseDuration
                + ", maxAttempts=" + maxAttempts + "]";
    }
}
