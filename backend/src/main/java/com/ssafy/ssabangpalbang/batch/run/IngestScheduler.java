package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.batch.BatchRunProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * 적재 파이프라인 정기 실행(S15P31F104-163). {@code batch.schedule.enabled=true}일 때만 빈이 생긴다(기본 꺼짐).
 *
 * <ul>
 *   <li>매일 04:00(Asia/Seoul, {@code batch.schedule.cron})에 아파트 → 실거래(최근 {@code batch.schedule.recent-months}개월,
 *       이번 달 포함)를 실행한다. 2026-10-22, 3개월이면 {@code 202608~202610}이다.</li>
 *   <li>수동 실행과 같은 {@link IngestJobRunner#startPipeline} 경로다. 이전 실행이 아직 진행 중이면 이번 회차는 건너뛰고
 *       로그만 남긴다.</li>
 *   <li>기동 시에는 실행하지 않는다(cron 시각에만).</li>
 *   <li>cron은 {@code @Scheduled} placeholder가 아니라 {@link BatchRunProperties}의 정규화된 값으로 등록한다. 그래서
 *       {@code BATCH_SCHEDULE_CRON}을 빈 값으로 두면 기본값(매일 04:00)으로 돈다(빈 placeholder는 기동 실패였다, 163 m3).</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(prefix = "batch.schedule", name = "enabled", havingValue = "true")
public class IngestScheduler implements SchedulingConfigurer {

    static final String ZONE = "Asia/Seoul";

    private static final Logger log = LoggerFactory.getLogger(IngestScheduler.class);
    private static final ZoneId SEOUL = ZoneId.of(ZONE);
    private static final DateTimeFormatter YEAR_MONTH_FORMAT = DateTimeFormatter.ofPattern("uuuuMM");

    private final IngestJobRunner jobRunner;
    private final BatchRunProperties properties;
    private final Clock clock;

    public IngestScheduler(IngestJobRunner jobRunner, BatchRunProperties properties, Clock clock) {
        this.jobRunner = Objects.requireNonNull(jobRunner);
        this.properties = Objects.requireNonNull(properties);
        this.clock = Objects.requireNonNull(clock);
        log.info("[batch-schedule] 적재 정기 실행 켜짐 · cron={} · zone={} · 최근 {}개월",
                properties.schedule().cron(), ZONE, properties.schedule().recentMonths());
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addCronTask(new CronTask(this::runScheduledPipeline, trigger()));
    }

    /** 정규화된 {@code batch.schedule.cron}(빈 값이면 기본값)과 Asia/Seoul로 만든 트리거. cron 형식 오류는 기동 실패다. */
    CronTrigger trigger() {
        return new CronTrigger(properties.schedule().cron(), SEOUL);
    }

    public void runScheduledPipeline() {
        Period period = recentPeriod();
        try {
            PipelineResult result = jobRunner.startPipeline(period.fromYm(), period.toYm(), PipelineTrigger.SCHEDULE);
            switch (result.status()) {
                case STARTED -> log.info("[batch-schedule] 정기 실행 시작 · runKey={} · fromYm={} · toYm={}",
                        result.runKey(), period.fromYm(), period.toYm());
                case ALREADY_RUNNING -> log.warn("[batch-schedule] 이전 실행이 진행 중이라 이번 회차를 건너뜁니다 · {}",
                        result.message());
                default -> log.error("[batch-schedule] 정기 실행을 시작하지 못했습니다 · status={} · {}",
                        result.status(), result.message());
            }
        } catch (RuntimeException exception) {
            log.error("[batch-schedule] 정기 실행 오류 · {}", exception.getClass().getSimpleName());
        }
    }

    /** 이번 달(Asia/Seoul) − (recentMonths − 1) ~ 이번 달. */
    Period recentPeriod() {
        YearMonth to = YearMonth.now(clock.withZone(SEOUL));
        YearMonth from = to.minusMonths(properties.schedule().recentMonths() - 1L);
        return new Period(from.format(YEAR_MONTH_FORMAT), to.format(YEAR_MONTH_FORMAT));
    }

    record Period(String fromYm, String toYm) {
    }
}
