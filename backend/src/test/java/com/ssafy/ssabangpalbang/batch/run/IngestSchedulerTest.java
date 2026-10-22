package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.batch.BatchRunProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.scheduling.support.SimpleTriggerContext;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-163 정기 실행: 기간 계산(Asia/Seoul, 최근 N개월), 켜기·끄기, 실행 경로를 확인한다. Job은 실행하지 않는다.
 */
class IngestSchedulerTest {

    private final IngestJobRunner jobRunner = mock(IngestJobRunner.class);

    @Test
    void 이천이십육년_시월_이십이일_새벽_네시면_최근_3개월은_202608부터_202610이다() {
        // 2026-10-22 04:00 KST = 2026-10-21T19:00Z
        IngestScheduler scheduler = scheduler("2026-10-21T19:00:00Z", 3);

        assertThat(scheduler.recentPeriod()).isEqualTo(new IngestScheduler.Period("202608", "202610"));
    }

    @Test
    void 이천이십칠년_일월이면_연도를_넘어_202611부터_202701이다() {
        // 2027-01-05 04:00 KST
        IngestScheduler scheduler = scheduler("2027-01-04T19:00:00Z", 3);

        assertThat(scheduler.recentPeriod()).isEqualTo(new IngestScheduler.Period("202611", "202701"));
    }

    @Test
    void 월은_UTC가_아니라_Asia_Seoul_기준이다() {
        // 2026-10-31T15:30Z = 2026-11-01 00:30 KST
        IngestScheduler scheduler = scheduler("2026-10-31T15:30:00Z", 3);

        assertThat(scheduler.recentPeriod()).isEqualTo(new IngestScheduler.Period("202609", "202611"));
    }

    @Test
    void recent_months가_1이면_이번_달만_수집한다() {
        IngestScheduler scheduler = scheduler("2026-10-21T19:00:00Z", 1);

        assertThat(scheduler.recentPeriod()).isEqualTo(new IngestScheduler.Period("202610", "202610"));
    }

    @Test
    void 정기_실행은_계산한_기간으로_파이프라인을_SCHEDULE로_시작한다() {
        when(jobRunner.startPipeline(anyString(), anyString(), any()))
                .thenReturn(new PipelineResult(RunStatus.STARTED, "20261022_001", 10L, "started"));

        scheduler("2026-10-21T19:00:00Z", 3).runScheduledPipeline();

        verify(jobRunner).startPipeline("202608", "202610", PipelineTrigger.SCHEDULE);
    }

    @Test
    void 이전_실행이_진행_중이면_예외_없이_이번_회차를_건너뛴다() {
        when(jobRunner.startPipeline(anyString(), anyString(), any()))
                .thenReturn(new PipelineResult(RunStatus.ALREADY_RUNNING, null, 7L, "running"));

        scheduler("2026-10-21T19:00:00Z", 3).runScheduledPipeline();

        verify(jobRunner).startPipeline("202608", "202610", PipelineTrigger.SCHEDULE);
    }

    @Test
    void 실행기_예외도_스케줄러_밖으로_던지지_않는다() {
        when(jobRunner.startPipeline(anyString(), anyString(), any())).thenThrow(new IllegalStateException("db"));

        scheduler("2026-10-21T19:00:00Z", 3).runScheduledPipeline();

        verify(jobRunner).startPipeline("202608", "202610", PipelineTrigger.SCHEDULE);
    }

    @Test
    void 기본_cron은_매일_04시_Asia_Seoul이다() {
        CronTrigger trigger = scheduler("2026-10-21T19:00:00Z", 3).trigger();

        assertThat(trigger.getExpression()).isEqualTo("0 0 4 * * *");
        // 2026-10-21 19:00 KST 다음 실행은 2026-10-22 04:00 KST(= 2026-10-21T19:00Z)
        Instant next = trigger.nextExecution(new SimpleTriggerContext(
                Clock.fixed(Instant.parse("2026-10-21T10:00:00Z"), ZoneOffset.UTC)
        ));
        assertThat(next).isEqualTo(Instant.parse("2026-10-21T19:00:00Z"));
    }

    @Test
    void 스케줄을_켜고_cron을_빈_값으로_두면_기본_cron으로_등록되고_기동이_실패하지_않는다() {
        new ApplicationContextRunner()
                .withUserConfiguration(SchedulingTestConfiguration.class, IngestScheduler.class)
                .withBean(IngestJobRunner.class, () -> mock(IngestJobRunner.class))
                .withBean(Clock.class, Clock::systemUTC)
                .withPropertyValues("batch.schedule.enabled=true", "batch.schedule.cron=")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(IngestScheduler.class);
                    assertThat(context.getBean(BatchRunProperties.class).schedule().cron()).isEqualTo("0 0 4 * * *");
                    assertThat(registeredCronExpressions(context)).containsExactly("0 0 4 * * *");
                    verifyNoInteractions(context.getBean(IngestJobRunner.class));
                });
    }

    @Test
    void 설정한_cron으로_작업을_등록한다() {
        new ApplicationContextRunner()
                .withUserConfiguration(SchedulingTestConfiguration.class, IngestScheduler.class)
                .withBean(IngestJobRunner.class, () -> mock(IngestJobRunner.class))
                .withBean(Clock.class, Clock::systemUTC)
                .withPropertyValues("batch.schedule.enabled=true", "batch.schedule.cron=0 30 5 * * *")
                .run(context -> assertThat(registeredCronExpressions(context)).containsExactly("0 30 5 * * *"));
    }

    @Test
    void 스케줄이_꺼져_있거나_설정이_없으면_스케줄러_빈을_만들지_않는다() {
        contextRunner()
                .withPropertyValues("batch.schedule.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(IngestScheduler.class));
        contextRunner()
                .run(context -> assertThat(context).doesNotHaveBean(IngestScheduler.class));
    }

    @Test
    void 스케줄을_켜면_스케줄러_빈을_만들고_기동만으로는_실행하지_않는다() {
        contextRunner()
                .withPropertyValues("batch.schedule.enabled=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(IngestScheduler.class);
                    verifyNoInteractions(context.getBean(IngestJobRunner.class));
                });
    }

    @Test
    void recent_months가_1보다_작으면_설정_오류다() {
        assertThatThrownBy(() -> new BatchRunProperties.Schedule(true, null, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 내부_Token은_toString에_드러나지_않는다() {
        BatchRunProperties properties = new BatchRunProperties(null, "secret-value-for-test");

        assertThat(properties.toString()).doesNotContain("secret-value-for-test").contains("[REDACTED]");
        assertThat(properties.schedule().enabled()).isFalse();
        assertThat(properties.schedule().recentMonths()).isEqualTo(3);
    }

    private IngestScheduler scheduler(String instant, int recentMonths) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        BatchRunProperties properties = new BatchRunProperties(
                new BatchRunProperties.Schedule(true, BatchRunProperties.Schedule.DEFAULT_CRON, recentMonths), "");
        return new IngestScheduler(jobRunner, properties, clock);
    }

    private static List<String> registeredCronExpressions(ApplicationContext context) {
        return context.getBeansOfType(ScheduledTaskHolder.class).values().stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .map(ScheduledTask::getTask)
                .filter(CronTask.class::isInstance)
                .map(task -> ((CronTask) task).getExpression())
                .toList();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @EnableConfigurationProperties(BatchRunProperties.class)
    static class SchedulingTestConfiguration {
    }

    private ApplicationContextRunner contextRunner() {
        IngestJobRunner runner = mock(IngestJobRunner.class);
        return new ApplicationContextRunner()
                .withBean(IngestJobRunner.class, () -> runner)
                .withBean(BatchRunProperties.class, () -> new BatchRunProperties(null, ""))
                .withBean(Clock.class, Clock::systemUTC)
                .withUserConfiguration(IngestScheduler.class);
    }
}
