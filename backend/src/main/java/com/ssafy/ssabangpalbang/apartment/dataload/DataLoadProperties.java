package com.ssafy.ssabangpalbang.apartment.dataload;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 공공데이터·카카오 적재 클라이언트 공용 설정({@code dataload.*}): 호출 간격·타임아웃.
 * 옛 {@code dataload}/{@code dataload-tx} 프로필 적재기와 그 설정(sigungu-codes, deal-year-months, dry-run)은
 * S15P31F104-163에서 제거했다. 적재 대상·기간은 {@code batch.ingest.*}와 파이프라인 요청이 정한다.
 */
@ConfigurationProperties(prefix = "dataload")
public class DataLoadProperties {

    private long requestDelayMs = 120;
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration readTimeout = Duration.ofSeconds(15);

    public long getRequestDelayMs() {
        return requestDelayMs;
    }

    public void setRequestDelayMs(long requestDelayMs) {
        this.requestDelayMs = requestDelayMs;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }
}
