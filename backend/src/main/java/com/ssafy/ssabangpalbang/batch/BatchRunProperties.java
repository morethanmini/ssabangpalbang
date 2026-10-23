package com.ssafy.ssabangpalbang.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 적재 파이프라인 실행 설정(S15P31F104-163, {@code batch.schedule.*}, {@code batch.internal-token}).
 * Job 내부 설정({@code batch.ingest.*})은 {@link BatchIngestProperties}가 갖는다.
 *
 * @param schedule      정기 실행. 기본은 꺼져 있고 운영은 {@code BATCH_SCHEDULE_ENABLED=true}로 켠다
 * @param internalToken {@code /internal/v1/batch/**} Bearer Token. 비어 있으면 내부 배치 API는 모든 요청을 거절한다
 */
@ConfigurationProperties(prefix = "batch")
public record BatchRunProperties(
        @DefaultValue Schedule schedule,
        @DefaultValue("") String internalToken
) {

    public BatchRunProperties {
        schedule = schedule == null ? new Schedule(false, Schedule.DEFAULT_CRON, Schedule.DEFAULT_RECENT_MONTHS)
                : schedule;
        internalToken = internalToken == null ? "" : internalToken.strip();
    }

    public boolean hasInternalToken() {
        return !internalToken.isEmpty();
    }

    @Override
    public String toString() {
        return "BatchRunProperties[schedule=" + schedule + ", internalToken=[REDACTED]]";
    }

    /**
     * @param enabled      정기 실행 여부
     * @param cron         실행 시각(Asia/Seoul). 비어 있으면 {@link #DEFAULT_CRON}. {@code IngestScheduler}가 이 정규화된 값으로
     *                     작업을 등록한다
     * @param recentMonths 실거래 수집 개월 수(이번 달 포함). 3이면 이번 달 − 2개월 ~ 이번 달
     */
    public record Schedule(
            @DefaultValue("false") boolean enabled,
            @DefaultValue(DEFAULT_CRON) String cron,
            @DefaultValue("3") int recentMonths
    ) {

        public static final String DEFAULT_CRON = "0 0 4 * * *";
        public static final int DEFAULT_RECENT_MONTHS = 3;

        public Schedule {
            cron = cron == null || cron.isBlank() ? DEFAULT_CRON : cron;
            if (recentMonths < 1) {
                throw new IllegalArgumentException("batch.schedule.recent-months는 1 이상이어야 합니다.");
            }
        }
    }
}
