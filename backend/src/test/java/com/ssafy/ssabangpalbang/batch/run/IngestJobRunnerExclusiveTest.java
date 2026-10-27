package com.ssafy.ssabangpalbang.batch.run;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-238 {@link IngestJobRunner#runExclusive}: 적재 Job이 없으면 작업을 실행하고, 실행 중이면 작업을 부르지 않고
 * {@link IngestJobRunningException}을 던진다. Batch 저장소는 mock이다.
 */
class IngestJobRunnerExclusiveTest {

    private final JobExplorer jobExplorer = mock(JobExplorer.class);
    private final IngestJobRunner runner = new IngestJobRunner(
            List.of(),
            mock(JobRepository.class),
            jobExplorer,
            mock(BatchMetadataQueryRepository.class),
            mock(RunKeyGenerator.class),
            mock(IngestPipelineExecutor.class)
    );

    @Test
    void 실행_중인_적재_Job이_없으면_작업을_실행하고_결과를_돌려준다() {
        when(jobExplorer.findRunningJobExecutions(anyString())).thenReturn(Set.of());

        assertThat(runner.runExclusive(() -> "병합 완료")).isEqualTo("병합 완료");
        assertThat(runner.isIngestActive()).isFalse();
    }

    @Test
    void 적재_Job이_실행_중이면_작업을_부르지_않고_실행_id를_담아_던진다() {
        JobExecution running = new JobExecution(new JobInstance(31L, IngestJobNames.TRANSACTION_SYNC), 31L,
                new JobParameters());
        running.setStatus(BatchStatus.STARTED);
        when(jobExplorer.findRunningJobExecutions(anyString())).thenReturn(Set.of());
        when(jobExplorer.findRunningJobExecutions(IngestJobNames.TRANSACTION_SYNC)).thenReturn(Set.of(running));
        AtomicBoolean called = new AtomicBoolean();

        IngestJobRunningException exception = catchThrowableOfType(
                IngestJobRunningException.class,
                () -> runner.runExclusive(() -> called.getAndSet(true))
        );

        assertThat(exception.getJobExecutionId()).isEqualTo(31L);
        assertThat(exception).hasMessageContaining(IngestJobNames.TRANSACTION_SYNC);
        assertThat(called).isFalse();
        assertThat(runner.isIngestActive()).isTrue();
    }

    @Test
    void 다른_관리자_변경이_잠금을_쥐고_있으면_기다리지_않고_던지고_같은_스레드는_재진입한다() throws Exception {
        // S15P31F104-226: 관리자 변경끼리도 한 번에 하나만, 뒤 요청은 409(대기 없음).
        when(jobExplorer.findRunningJobExecutions(anyString())).thenReturn(Set.of());
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<String> first = executor.submit(() -> runner.runExclusive(() -> {
                holding.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                return "재연결";
            }));
            assertThat(holding.await(10, TimeUnit.SECONDS)).isTrue();
            AtomicBoolean called = new AtomicBoolean();

            IngestJobRunningException exception = catchThrowableOfType(
                    IngestJobRunningException.class,
                    () -> runner.runExclusive(() -> called.getAndSet(true))
            );

            assertThat(exception).isNotNull();
            assertThat(exception.getJobExecutionId()).isNull();
            assertThat(called).isFalse();
            release.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo("재연결");
            assertThat(runner.runExclusive(() -> runner.runExclusive(() -> "중첩"))).isEqualTo("중첩");
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }
}
