package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkRepository;
import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.support.SqlStates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 기동 시 중단 실행 정리(S15P31F104-162). 서버가 배치 처리 중에 죽으면 Spring Batch 실행은 {@code STARTED}, 원장은
 * {@code RUNNING}으로 남아 같은 runKey로 재시작할 수 없다. 기동이 끝나면({@link ApplicationReadyEvent}) 적재 Job
 * ({@link IngestJobNames#ALL})의 {@code STARTING}·{@code STARTED}·{@code STOPPING} 실행과 그 Step 실행을 {@code FAILED}
 * (종료 시각, ExitStatus {@code FAILED} + {@value #EXIT_DESCRIPTION})로, 같은 runKey의 {@code RUNNING} 원장을
 * {@code FAILED}·{@code last_error_code='INTERRUPTED'}로 바꾼다.
 *
 * <ul>
 *   <li>전제: 배치를 실행하는 애플리케이션 인스턴스가 하나다. 그러면 기동 시점에 실행 중인 배치는 있을 수 없으므로 남아 있는
 *       실행 중 상태는 모두 중단된 것이다. 시간 기준(오래 갱신 없음)은 긴 Chunk와 겹쳐 오판할 수 있어 쓰지 않는다.</li>
 *   <li>다른 Job 이름의 실행, {@code COMPLETED}·{@code FAILED} 실행, {@code DONE} 원장은 바꾸지 않는다.</li>
 *   <li>{@link IngestJobRunner}와 같은 잠금 안에서 실행하고, 이 JVM이 이미 등록한 실행은 건드리지 않는다
 *       (웹 서버가 기동 완료 전에 요청을 받아 실행을 등록한 경우).</li>
 *   <li>원장을 먼저, 메타를 나중에 바꾼다. 중간에 실패해도 메타가 실행 중으로 남아 다음 기동에서 다시 정리된다.</li>
 *   <li>정리에 실패해도 애플리케이션 기동은 막지 않는다(로그만 남긴다). 이때 남은 실행 때문에 재시작은
 *       {@code ALREADY_RUNNING}으로 거절된다.</li>
 *   <li>226 재연결 이력: 같은 잠금 안에서 {@code RUNNING}으로 남은 {@code transaction_relink_history}를 끝낸다(무엇이든 커밋했으면
 *       {@code PARTIAL}, 아니면 {@code FAILED}, {@code last_error='INTERRUPTED'}). 재연결은 잠금을 쥔 채 끝까지 실행하므로 잠금을 잡은
 *       시점의 {@code RUNNING} 이력은 모두 중단된 것이다. 재시도로 이어서 실행할 수 있다.</li>
 * </ul>
 */
@Component
public class InterruptedExecutionRecovery {

    public static final String INTERRUPTED_ERROR_CODE = "INTERRUPTED";
    public static final String EXIT_DESCRIPTION = "interrupted by restart";
    static final String LEDGER_MESSAGE = "서버 중단으로 실행이 끊겨 기동 시 FAILED로 정리했습니다.";

    private static final Logger log = LoggerFactory.getLogger(InterruptedExecutionRecovery.class);

    private final JobExplorer jobExplorer;
    private final JobRepository jobRepository;
    private final IngestTaskLedgerRepository ledgerRepository;
    private final IngestJobRunner jobRunner;
    private final TransactionRelinkRepository relinkRepository;

    public InterruptedExecutionRecovery(
            JobExplorer jobExplorer,
            JobRepository jobRepository,
            IngestTaskLedgerRepository ledgerRepository,
            IngestJobRunner jobRunner,
            TransactionRelinkRepository relinkRepository
    ) {
        this.jobExplorer = Objects.requireNonNull(jobExplorer);
        this.jobRepository = Objects.requireNonNull(jobRepository);
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository);
        this.jobRunner = Objects.requireNonNull(jobRunner);
        this.relinkRepository = Objects.requireNonNull(relinkRepository);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            RecoveryResult result = jobRunner.runExclusively(this::recover);
            log.info("[batch-recovery] 기동 시 중단 실행 정리 · 실행 {}건 · Step 실행 {}건 · 원장 {}건 · 재연결 이력 {}건",
                    result.jobExecutions(), result.stepExecutions(), result.tasks(), result.relinkHistories());
        } catch (RuntimeException exception) {
            // 정리하지 못한 실행 중 메타는 재기동(다음 기동 시 정리)으로만 풀린다(docs/BATCH_INGEST.md 12.4).
            log.error("[batch-recovery] 기동 시 중단 실행 정리 실패, 원인 해결 후 재기동이 필요합니다 · {} · sqlState={}",
                    exception.getClass().getSimpleName(), SqlStates.of(exception));
        }
    }

    /** {@link IngestJobRunner} 잠금 안에서 호출한다. */
    RecoveryResult recover() {
        int jobExecutions = 0;
        int stepExecutions = 0;
        int tasks = 0;
        for (String jobName : IngestJobNames.ALL) {
            List<JobExecution> running = jobExplorer.findRunningJobExecutions(jobName).stream()
                    .sorted(Comparator.comparing(JobExecution::getId))
                    .toList();
            for (JobExecution execution : running) {
                if (jobRunner.isLaunchedByThisInstance(execution.getId())) {
                    continue;
                }
                String runKey = execution.getJobParameters()
                        .getString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER);
                int failedTasks = runKey == null ? 0
                        : ledgerRepository.failRunningTasks(runKey, INTERRUPTED_ERROR_CODE, LEDGER_MESSAGE);
                int failedSteps = failExecution(execution);
                jobExecutions++;
                stepExecutions += failedSteps;
                tasks += failedTasks;
                log.warn("[batch-recovery] 중단된 실행을 FAILED로 정리 · job={} · jobExecutionId={} · runKey={}"
                                + " · Step 실행 {}건 · 원장 {}건",
                        jobName, execution.getId(), runKey, failedSteps, failedTasks);
            }
        }
        List<Long> relinkHistories = relinkRepository.finishInterrupted(INTERRUPTED_ERROR_CODE);
        if (!relinkHistories.isEmpty()) {
            log.warn("[batch-recovery] 중단된 재연결 이력을 정리 · historyIds={}", relinkHistories);
        }
        return new RecoveryResult(jobExecutions, stepExecutions, tasks, relinkHistories.size());
    }

    private int failExecution(JobExecution execution) {
        LocalDateTime now = LocalDateTime.now();
        int failedSteps = 0;
        for (StepExecution stepExecution : execution.getStepExecutions()) {
            if (!stepExecution.getStatus().isRunning()) {
                continue;
            }
            stepExecution.setStatus(BatchStatus.FAILED);
            stepExecution.setExitStatus(ExitStatus.FAILED.addExitDescription(EXIT_DESCRIPTION));
            stepExecution.setEndTime(now);
            jobRepository.update(stepExecution);
            failedSteps++;
        }
        execution.setStatus(BatchStatus.FAILED);
        execution.setExitStatus(ExitStatus.FAILED.addExitDescription(EXIT_DESCRIPTION));
        execution.setEndTime(now);
        jobRepository.update(execution);
        return failedSteps;
    }

    record RecoveryResult(int jobExecutions, int stepExecutions, int tasks, int relinkHistories) {
    }
}
