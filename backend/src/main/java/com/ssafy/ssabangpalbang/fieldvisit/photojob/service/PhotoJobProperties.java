package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Set;

/**
 * 사진 작업 큐 설정이다. {@code enabled=false}(기본)이면 작업을 만들지 않고
 * 스케줄러·Kafka 리스너도 등록하지 않는다.
 */
@ConfigurationProperties(prefix = "ssabangpalbang.fieldvisit.photo-job")
public record PhotoJobProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("field-visit.photo-job.request.v1") String requestTopic,
        @DefaultValue("field-visit.photo-job.result.v1") String resultTopic,
        @DefaultValue("field-visit.photo-job.result.dlt.v1") String resultDltTopic,
        @DefaultValue("ssabangpalbang-backend-photo-job-v1") String consumerGroup,
        @DefaultValue("10s") Duration publishTimeout,
        @DefaultValue("2s") Duration resultRetryBackoff,
        @DefaultValue("5") long resultMaxRetries,
        @DefaultValue("1s") Duration outboxPollInterval,
        @DefaultValue("50") int batchSize,
        @DefaultValue("10") int dispatchMaxAttempts,
        @DefaultValue("1s") Duration dispatchRetryInitialDelay,
        @DefaultValue("1m") Duration dispatchRetryMaxDelay,
        @DefaultValue("30s") Duration watchdogInterval,
        @DefaultValue("5m") Duration pendingTimeout,
        @DefaultValue("5m") Duration processingTimeout,
        @DefaultValue("3") int maxUserRetries
) {

    public PhotoJobProperties {
        positive(publishTimeout, "publish-timeout");
        positive(outboxPollInterval, "outbox-poll-interval");
        positive(dispatchRetryInitialDelay, "dispatch-retry-initial-delay");
        positive(dispatchRetryMaxDelay, "dispatch-retry-max-delay");
        positive(watchdogInterval, "watchdog-interval");
        positive(pendingTimeout, "pending-timeout");
        positive(processingTimeout, "processing-timeout");
        if (resultRetryBackoff == null || resultRetryBackoff.isNegative()
                || resultMaxRetries < 0) {
            throw new IllegalArgumentException(
                    "photo-job result retry settings are invalid"
            );
        }
        if (batchSize < 1 || dispatchMaxAttempts < 1 || maxUserRetries < 0) {
            throw new IllegalArgumentException(
                    "photo-job counts are invalid"
            );
        }
        if (dispatchRetryInitialDelay.compareTo(dispatchRetryMaxDelay) > 0) {
            throw new IllegalArgumentException(
                    "photo-job initial retry delay must not exceed max delay"
            );
        }
        if (enabled) {
            requireText(requestTopic, "request-topic");
            requireText(resultTopic, "result-topic");
            requireText(resultDltTopic, "result-dlt-topic");
            requireText(consumerGroup, "consumer-group");
            if (Set.of(requestTopic, resultTopic, resultDltTopic).size() != 3) {
                throw new IllegalArgumentException(
                        "photo-job Kafka topic names must differ"
                );
            }
        }
    }

    public Duration dispatchRetryDelay(int failedAttempts) {
        int exponent = Math.max(0, Math.min(failedAttempts - 1, 30));
        try {
            Duration delay = dispatchRetryInitialDelay.multipliedBy(1L << exponent);
            return delay.compareTo(dispatchRetryMaxDelay) > 0
                    ? dispatchRetryMaxDelay
                    : delay;
        } catch (ArithmeticException exception) {
            return dispatchRetryMaxDelay;
        }
    }

    private static void positive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
