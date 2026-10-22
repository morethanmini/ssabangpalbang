package com.ssafy.ssabangpalbang.batch.run;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 적재 Job(아파트·실거래) 실행·재시작 진입점(S15P31F104-162).
 *
 * <ul>
 *   <li><b>동시 실행 차단</b>: 두 Job은 합쳐서 한 번에 하나만 실행한다. JVM 잠금을 잡은 상태에서
 *       {@link JobExplorer#findRunningJobExecutions}로 실행 중인 적재 Job을 확인하고, 실행 등록(JobExecution 저장)까지
 *       같은 잠금 안에서 한다. 검사만으로는 두 요청이 동시에 "실행 중 없음"을 볼 수 있기 때문이다.
 *       배치를 실행하는 애플리케이션 인스턴스가 하나라는 전제다(docs/BATCH_INGEST.md 12절). DB 잠금은 두지 않는다.</li>
 *   <li><b>비동기 실행</b>: 실행 등록 뒤 Job은 전용 스레드에서 진행되고 {@code restart}는 바로 돌아온다.
 *       잠금은 등록까지만 잡으므로 실행 중 요청은 기다리지 않고 {@code ALREADY_RUNNING}을 받는다.</li>
 *   <li><b>재시작</b>: 같은 JobParameters(= 같은 JobInstance)로 다시 실행한다. 완료 Partition 건너뛰기는 Spring Batch
 *       재시작에 맡긴다(Partition 이름이 결정적이라 완료 Partition은 다시 실행되지 않는다). 원장을 보고 건너뛰지 않는다.</li>
 * </ul>
 */
@Component
public class IngestJobRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestJobRunner.class);
    private static final String THREAD_NAME_PREFIX = "ingest-job-";

    private final Map<String, Job> jobs;
    private final JobExplorer jobExplorer;
    private final BatchMetadataQueryRepository metadataQueryRepository;
    private final TaskExecutorJobLauncher launcher;
    private final ReentrantLock lock = new ReentrantLock();
    private final Set<Long> launchedExecutionIds = ConcurrentHashMap.newKeySet();

    public IngestJobRunner(
            List<Job> jobs,
            JobRepository jobRepository,
            JobExplorer jobExplorer,
            BatchMetadataQueryRepository metadataQueryRepository
    ) {
        Map<String, Job> ingestJobs = new LinkedHashMap<>();
        for (Job job : jobs) {
            if (IngestJobNames.contains(job.getName())) {
                ingestJobs.put(job.getName(), job);
            }
        }
        this.jobs = Map.copyOf(ingestJobs);
        this.jobExplorer = Objects.requireNonNull(jobExplorer);
        this.metadataQueryRepository = Objects.requireNonNull(metadataQueryRepository);
        this.launcher = asyncLauncher(Objects.requireNonNull(jobRepository));
    }

    /**
     * 같은 runKey의 실패한 실행을 같은 JobParameters로 재시작한다.
     *
     * <ul>
     *   <li>적재 Job 이름이 아니거나 runKey가 비면 {@code INVALID}</li>
     *   <li>그 runKey의 JobInstance가 없으면 {@code NOT_FOUND}</li>
     *   <li>마지막 실행이 {@code COMPLETED}면 {@code ALREADY_COMPLETED}(새 runKey로 실행해야 한다)</li>
     *   <li>마지막 실행이 실행 중이거나, 다른 적재 Job이 실행 중이면 {@code ALREADY_RUNNING}</li>
     *   <li>마지막 실행이 {@code FAILED}·{@code STOPPED}면 재시작하고 {@code STARTED}. 그 밖의 상태는 {@code INVALID}</li>
     * </ul>
     */
    public RunResult restart(String jobName, String runKey) {
        Job job = jobName == null ? null : jobs.get(jobName);
        if (job == null) {
            return RunResult.invalid("적재 Job 이름이 아닙니다(" + IngestJobNames.ALL + " 중 하나여야 합니다).");
        }
        if (runKey == null || runKey.isBlank()) {
            return RunResult.invalid("runKey가 필요합니다.");
        }
        lock.lock();
        try {
            List<Long> instanceIds = metadataQueryRepository.findJobInstanceIdsByRunKey(jobName, runKey);
            if (instanceIds.isEmpty()) {
                return RunResult.notFound("실행 기록이 없습니다 · job=" + jobName + " · runKey=" + runKey);
            }
            if (instanceIds.size() > 1) {
                // transactionSyncJob을 같은 runKey·다른 기간으로 실행한 경우. 어느 실행을 이을지 정할 수 없다.
                return RunResult.invalid("같은 runKey로 파라미터가 다른 실행이 " + instanceIds.size()
                        + "개 있어 재시작할 실행을 정할 수 없습니다 · job=" + jobName + " · runKey=" + runKey);
            }
            JobInstance instance = jobExplorer.getJobInstance(instanceIds.get(0));
            JobExecution last = instance == null ? null : jobExplorer.getLastJobExecution(instance);
            if (last == null) {
                return RunResult.notFound("실행 기록이 없습니다 · job=" + jobName + " · runKey=" + runKey);
            }
            BatchStatus lastStatus = last.getStatus();
            if (lastStatus == BatchStatus.COMPLETED) {
                return RunResult.alreadyCompleted(last.getId(),
                        "이미 완료된 runKey입니다. 다시 실행하려면 새 runKey로 실행하세요 · job=" + jobName
                                + " · runKey=" + runKey);
            }
            if (lastStatus.isRunning()) {
                return RunResult.alreadyRunning(last.getId(),
                        "같은 runKey의 실행이 진행 중입니다 · job=" + jobName + " · jobExecutionId=" + last.getId());
            }
            if (lastStatus != BatchStatus.FAILED && lastStatus != BatchStatus.STOPPED) {
                return RunResult.invalid("재시작할 수 없는 상태입니다(" + lastStatus + ") · job=" + jobName
                        + " · runKey=" + runKey);
            }
            Optional<JobExecution> running = findRunningIngestExecution();
            if (running.isPresent()) {
                JobExecution execution = running.get();
                return RunResult.alreadyRunning(execution.getId(),
                        "다른 적재 Job이 실행 중입니다 · job=" + execution.getJobInstance().getJobName()
                                + " · jobExecutionId=" + execution.getId());
            }

            JobExecution execution = launcher.run(job, last.getJobParameters());
            launchedExecutionIds.add(execution.getId());
            log.info("[batch-run] 재시작 · job={} · runKey={} · 이전 jobExecutionId={} · 새 jobExecutionId={}",
                    jobName, runKey, last.getId(), execution.getId());
            return RunResult.started(execution.getId(),
                    "재시작했습니다 · job=" + jobName + " · runKey=" + runKey + " · jobExecutionId=" + execution.getId());
        } catch (JobExecutionAlreadyRunningException exception) {
            return RunResult.alreadyRunning(null, "같은 runKey의 실행이 진행 중입니다 · job=" + jobName);
        } catch (JobInstanceAlreadyCompleteException exception) {
            return RunResult.alreadyCompleted(null,
                    "이미 완료된 runKey입니다. 다시 실행하려면 새 runKey로 실행하세요 · job=" + jobName);
        } catch (JobRestartException | JobParametersInvalidException exception) {
            log.warn("[batch-run] 재시작 거절 · job={} · runKey={} · {}",
                    jobName, runKey, exception.getClass().getSimpleName());
            return RunResult.invalid("재시작할 수 없습니다 · job=" + jobName + " · runKey=" + runKey + " · "
                    + exception.getMessage());
        } finally {
            lock.unlock();
        }
    }

    /** 실행 중(STARTING·STARTED·STOPPING)인 적재 Job 실행. 여럿이면 id가 가장 작은 것. */
    Optional<JobExecution> findRunningIngestExecution() {
        return IngestJobNames.ALL.stream()
                .flatMap(name -> jobExplorer.findRunningJobExecutions(name).stream())
                .min(Comparator.comparing(JobExecution::getId));
    }

    /** 실행·재시작과 같은 잠금 안에서 실행한다(기동 시 정리용). */
    <T> T runExclusively(Supplier<T> action) {
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    /** 이 JVM이 등록한 실행이면 true. 기동 시 정리는 이 실행을 중단된 실행으로 보지 않는다. */
    boolean isLaunchedByThisInstance(Long jobExecutionId) {
        return jobExecutionId != null && launchedExecutionIds.contains(jobExecutionId);
    }

    private static TaskExecutorJobLauncher asyncLauncher(JobRepository jobRepository) {
        TaskExecutorJobLauncher jobLauncher = new TaskExecutorJobLauncher();
        jobLauncher.setJobRepository(jobRepository);
        jobLauncher.setTaskExecutor(new SimpleAsyncTaskExecutor(THREAD_NAME_PREFIX));
        try {
            jobLauncher.afterPropertiesSet();
        } catch (Exception exception) {
            throw new IllegalStateException("적재 Job 실행기를 만들지 못했습니다.", exception);
        }
        return jobLauncher;
    }
}
