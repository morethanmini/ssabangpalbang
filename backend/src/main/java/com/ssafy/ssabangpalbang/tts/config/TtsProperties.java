package com.ssafy.ssabangpalbang.tts.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * AI-019 팔방이 음성. {@code enabled=false}(기본)면 앱 요청은 DISABLED(문장만)로 답하고 GPU 창구는 열리지 않는다.
 *
 * @param leaseDuration 워커가 맡은 뒤 끝내야 하는 시간. 지나면 다른 워커가 다시 맡는다.
 * @param maxAttempts   한 문장을 만들어 보는 최대 횟수
 * @param claimWindow   이 시간 안에 요청된 작업만 맡는다(아무도 기다리지 않는 오래된 작업은 건너뜀)
 * @param retryAfter    실패한 뒤 이 시간이 지나 다시 요청되면 한 번 더 만들어 본다
 */
@ConfigurationProperties(prefix = "ssabangpalbang.tts")
public record TtsProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("2m") Duration leaseDuration,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue("30m") Duration claimWindow,
        @DefaultValue("10m") Duration retryAfter
) {
}
