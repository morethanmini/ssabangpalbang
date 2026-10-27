package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSyncJobConfig;
import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.support.SqlStates;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncJobParametersValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 적재 Job(아파트·실거래) 실행·재시작 진입점(S15P31F104-162). 163이 같은 클래스에 새 파이프라인 실행
 * ({@link #startPipeline})을 추가했고, 같은 잠금·검사를 쓴다.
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
 *   <li><b>파이프라인</b>(163): 파이프라인 전용 스레드({@link IngestPipelineExecutor})를 등록한 뒤 새 runKey로 아파트 Job을
 *       등록하고, 그 스레드가 아파트 Job 종료를 기다린 뒤 같은 runKey로 실거래 Job을 실행한다. 파이프라인이 끝날 때까지
 *       (두 Job 사이 대기 포함) 새 파이프라인·재시작은 {@code ALREADY_RUNNING}이다.</li>
 * </ul>
 */
@Component
public class IngestJobRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestJobRunner.class);
    private static final String THREAD_NAME_PREFIX = "ingest-job-";
    private static final Duration DEFAULT_PIPELINE_POLL_INTERVAL = Duration.ofSeconds(2);
    /** 상태 조회 연속 실패 로그 간격(회). 2초 간격이면 약 1분마다 1줄. */
    private static final int POLL_FAILURE_LOG_INTERVAL = 30;
    private static final String APARTMENT_WORKER_STEP_PREFIX = ApartmentSyncJobConfig.WORKER_STEP_NAME + ":";

    private final Map<String, Job> jobs;
    private final JobExplorer jobExplorer;
    private final BatchMetadataQueryRepository metadataQueryRepository;
    private final RunKeyGenerator runKeyGenerator;
    private final IngestPipelineExecutor pipelineExecutor;
    private final TaskExecutorJobLauncher launcher;
    private final ReentrantLock lock = new ReentrantLock();
    private final Set<Long> launchedExecutionIds = ConcurrentHashMap.newKeySet();
    /** 진행 중인 파이프라인의 runKey. 쓰기는 {@link #lock} 안에서만 한다. */
    private volatile String activePipelineRunKey;
    private volatile Duration pipelinePollInterval = DEFAULT_PIPELINE_POLL_INTERVAL;

    public IngestJobRunner(
            List<Job> jobs,
            JobRepository jobRepository,
            JobExplorer jobExplorer,
            BatchMetadataQueryRepository metadataQueryRepository,
            RunKeyGenerator runKeyGenerator,
            IngestPipelineExecutor pipelineExecutor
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
        this.runKeyGenerator = Objects.requireNonNull(runKeyGenerator);
        this.pipelineExecutor = Objects.requireNonNull(pipelineExecutor);
        this.launcher = asyncLauncher(Objects.requireNonNull(jobRepository));
    }

    /**
     * 새 runKey로 {@code apartmentSyncJob} → {@code transactionSyncJob(runKey, fromYm, toYm)}을 순서대로 실행한다
     * (S15P31F104-163). 아파트 Job 등록까지만 이 스레드에서 하고 바로 돌아온다.
     *
     * <ul>
     *   <li>기간이 실거래 Job 파라미터 검증(160 {@code TransactionSyncJobParametersValidator})을 통과하지 못하면
     *       {@code INVALID}. 아무것도 실행하지 않는다.</li>
     *   <li>파이프라인이 진행 중이거나 적재 Job이 실행 중이면 {@code ALREADY_RUNNING}. 아무것도 실행하지 않는다.</li>
     *   <li>아파트 Job을 등록하면 {@code STARTED}(runKey, 아파트 jobExecutionId). 이후 아파트 Job이 {@code COMPLETED}
     *       또는 {@code FAILED}(일부 Partition 실패)로 끝나면 실거래 Job을 같은 runKey로 실행한다.
     *       완료된 아파트 Partition이 하나도 없으면(모든 Partition 실패, Partition 단계 전 실패 포함, 2026-10-21 사용자
     *       결정 D3) 실행하지 않는다. {@code STOPPED}·{@code ABANDONED}·{@code UNKNOWN}이면 실행하지 않는다.</li>
     *   <li>아파트 Job 등록이 거절되면(이미 실행 중·파라미터 오류 등) 실거래 Job도 실행하지 않는다.</li>
     *   <li>파이프라인 실행기가 등록을 거절하면(서버 종료 중) 아파트 Job도 등록하지 않고 {@code INVALID}다.</li>
     * </ul>
     */
    public PipelineResult startPipeline(String fromYm, String toYm, PipelineTrigger trigger) {
        Objects.requireNonNull(trigger, "trigger");
        Job apartmentJob = jobs.get(IngestJobNames.APARTMENT_SYNC);
        Job transactionJob = jobs.get(IngestJobNames.TRANSACTION_SYNC);
        if (apartmentJob == null || transactionJob == null) {
            return PipelineResult.invalid("적재 Job이 등록돼 있지 않습니다(" + IngestJobNames.ALL + ").");
        }
        if (fromYm == null || toYm == null) {
            return PipelineResult.invalid("fromYm·toYm(yyyyMM)이 필요합니다.");
        }
        lock.lock();
        try {
            String runKey;
            try {
                runKey = runKeyGenerator.next();
            } catch (IllegalStateException exception) {
                return PipelineResult.invalid(exception.getMessage());
            }
            JobParameters transactionParameters = new JobParametersBuilder()
                    .addString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER, runKey)
                    .addString(TransactionSyncJobParametersValidator.FROM_YM_PARAMETER, fromYm)
                    .addString(TransactionSyncJobParametersValidator.TO_YM_PARAMETER, toYm)
                    .toJobParameters();
            try {
                transactionJob.getJobParametersValidator().validate(transactionParameters);
            } catch (JobParametersInvalidException exception) {
                return PipelineResult.invalid("실행 기간이 올바르지 않습니다 · " + exception.getMessage());
            }
            String activeRunKey = activePipelineRunKey;
            Optional<JobExecution> running = findRunningIngestExecution();
            if (running.isPresent()) {
                JobExecution execution = running.get();
                return PipelineResult.alreadyRunning(execution.getId(),
                        "적재 Job이 실행 중입니다 · job=" + execution.getJobInstance().getJobName()
                                + " · jobExecutionId=" + execution.getId());
            }
            if (activeRunKey != null) {
                return PipelineResult.alreadyRunning(null, "적재 파이프라인이 진행 중입니다 · runKey=" + activeRunKey);
            }

            // 파이프라인 스레드를 먼저 등록하고 아파트 Job을 등록한다. 실행기가 거절하면(서버 종료 중) 아무것도 실행하지 않은 채
            // 실패를 돌려준다. 아파트 Job을 먼저 등록하면 거절됐을 때 실거래 Job 없이 아파트 Job만 도는 상태가 된다.
            CompletableFuture<Long> apartmentLaunch = new CompletableFuture<>();
            try {
                pipelineExecutor.execute(() -> continuePipeline(
                        runKey, apartmentLaunch, transactionJob, transactionParameters, trigger
                ));
            } catch (TaskRejectedException exception) {
                log.error("[batch-pipeline] 파이프라인 실행기가 등록을 거절해 파이프라인을 시작하지 않습니다(서버 종료 중 등)"
                                + " · trigger={} · runKey={} · {}",
                        trigger, runKey, exception.getClass().getSimpleName());
                return PipelineResult.invalid("서버가 종료 중이라 적재 파이프라인을 시작하지 못했습니다. 아무것도 실행하지 않았습니다.");
            }
            activePipelineRunKey = runKey;
            try {
                JobExecution apartment = launcher.run(apartmentJob, new JobParametersBuilder()
                        .addString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER, runKey)
                        .toJobParameters());
                launchedExecutionIds.add(apartment.getId());
                apartmentLaunch.complete(apartment.getId());
            } finally {
                if (!apartmentLaunch.isDone()) {
                    // 아파트 Job 등록 실패: 대기 중인 파이프라인 스레드를 끝내고 진행 표시를 지운다.
                    apartmentLaunch.cancel(false);
                    activePipelineRunKey = null;
                }
            }
            long apartmentExecutionId = apartmentLaunch.join();
            log.info("[batch-pipeline] 시작 · trigger={} · runKey={} · fromYm={} · toYm={} · 아파트 jobExecutionId={}",
                    trigger, runKey, fromYm, toYm, apartmentExecutionId);
            return PipelineResult.started(runKey, apartmentExecutionId,
                    "적재 파이프라인을 시작했습니다 · runKey=" + runKey + " · 아파트 jobExecutionId=" + apartmentExecutionId);
        } catch (JobExecutionAlreadyRunningException exception) {
            return PipelineResult.alreadyRunning(null, "아파트 Job이 이미 실행 중입니다.");
        } catch (JobInstanceAlreadyCompleteException | JobRestartException | JobParametersInvalidException exception) {
            log.warn("[batch-pipeline] 아파트 Job 시작 거절 · trigger={} · {}", trigger, exception.getClass().getSimpleName());
            return PipelineResult.invalid("아파트 Job을 시작하지 못했습니다 · " + exception.getMessage());
        } finally {
            lock.unlock();
        }
    }

    /**
     * 같은 runKey의 실패한 실행을 같은 JobParameters로 재시작한다.
     *
     * <ul>
     *   <li>적재 Job 이름이 아니거나 runKey가 비면 {@code INVALID}</li>
     *   <li>그 runKey의 JobInstance가 없으면 {@code NOT_FOUND}</li>
     *   <li>마지막 실행이 {@code COMPLETED}면 {@code ALREADY_COMPLETED}(새 runKey로 실행해야 한다)</li>
     *   <li>마지막 실행이 실행 중이거나, 다른 적재 Job이 실행 중이거나, 파이프라인(163)이 진행 중이면 {@code ALREADY_RUNNING}</li>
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
            String activeRunKey = activePipelineRunKey;
            if (activeRunKey != null) {
                // 163: 파이프라인이 아파트 Job 종료 후 실거래 Job 등록 전(대기 중)이면 실행 중 실행이 없어도 막는다.
                return RunResult.alreadyRunning(null, "적재 파이프라인이 진행 중입니다 · runKey=" + activeRunKey);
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

    /**
     * 새 runKey로 지정한 구·기간만 {@code transactionSyncJob}을 실행한다(S15P31F104-207 원문 보완 재수집). 아파트 Job은 돌리지
     * 않는다. 실행·재시작·파이프라인과 같은 잠금 안에서 실행 중 검사 후 등록하고 바로 돌아온다.
     *
     * <ul>
     *   <li>구 목록이 비었거나 형식이 다르면 {@code INVALID}({@code LAWD_CODES}), 기간이 실거래 Job 파라미터 검증을 통과하지 못하면
     *       {@code INVALID}({@code PERIOD}). 아무것도 실행하지 않는다.</li>
     *   <li>잠금은 기다리지 않는다({@code tryLock}, 관리자 요청이라 {@link #runExclusive}와 같다). 다른 스레드가 잠금을 쥐고 있으면
     *       (다른 실행 등록·관리자 변경 중) 바로 {@code ALREADY_RUNNING}(jobExecutionId null).</li>
     *   <li>적재 Job이 실행 중이거나 파이프라인이 진행 중이면 {@code ALREADY_RUNNING}.</li>
     *   <li>등록하면 {@code STARTED}(runKey, 실거래 jobExecutionId). Job 파라미터는 {@code runKey, fromYm, toYm, lawdCodes}다.</li>
     * </ul>
     *
     * @param lawdCodes 시군구 코드 5자리 목록(중복은 한 번만). 설정 {@code batch.ingest.lawd-codes} 포함 여부는 호출자가 확인한다
     */
    public TransactionRecollectResult startTransactionRecollect(
            List<String> lawdCodes,
            String fromYm,
            String toYm,
            PipelineTrigger trigger
    ) {
        Objects.requireNonNull(trigger, "trigger");
        Job transactionJob = jobs.get(IngestJobNames.TRANSACTION_SYNC);
        if (transactionJob == null) {
            return TransactionRecollectResult.invalid(TransactionRecollectResult.InvalidCause.JOB_NOT_REGISTERED,
                    "실거래 적재 Job이 등록돼 있지 않습니다.");
        }
        if (lawdCodes == null || lawdCodes.isEmpty()) {
            return TransactionRecollectResult.invalid(TransactionRecollectResult.InvalidCause.LAWD_CODES,
                    "lawdCodes가 필요합니다.");
        }
        if (fromYm == null || toYm == null) {
            return TransactionRecollectResult.invalid(TransactionRecollectResult.InvalidCause.PERIOD,
                    "fromYm·toYm(yyyyMM)이 필요합니다.");
        }
        String lawdCodesValue = TransactionSyncJobParametersValidator.formatLawdCodes(
                List.copyOf(new LinkedHashSet<>(lawdCodes))
        );
        try {
            TransactionSyncJobParametersValidator.parseLawdCodes(lawdCodesValue);
        } catch (IllegalArgumentException exception) {
            return TransactionRecollectResult.invalid(TransactionRecollectResult.InvalidCause.LAWD_CODES,
                    "lawdCodes는 쉼표로 구분한 5자리 숫자여야 합니다.");
        }
        if (!lock.tryLock()) {
            return TransactionRecollectResult.alreadyRunning(null, "다른 적재 등록 또는 관리자 변경이 실행 중입니다.");
        }
        try {
            String runKey;
            try {
                runKey = runKeyGenerator.next();
            } catch (IllegalStateException exception) {
                return TransactionRecollectResult.invalid(TransactionRecollectResult.InvalidCause.RUN_KEY_EXHAUSTED,
                        exception.getMessage());
            }
            JobParameters parameters = new JobParametersBuilder()
                    .addString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER, runKey)
                    .addString(TransactionSyncJobParametersValidator.FROM_YM_PARAMETER, fromYm)
                    .addString(TransactionSyncJobParametersValidator.TO_YM_PARAMETER, toYm)
                    .addString(TransactionSyncJobParametersValidator.LAWD_CODES_PARAMETER, lawdCodesValue)
                    .toJobParameters();
            try {
                transactionJob.getJobParametersValidator().validate(parameters);
            } catch (JobParametersInvalidException exception) {
                // runKey는 방금 만든 값이고 lawdCodes는 위에서 확인했으므로 남는 검증 실패는 기간이다.
                return TransactionRecollectResult.invalid(TransactionRecollectResult.InvalidCause.PERIOD,
                        "재수집 기간이 올바르지 않습니다 · " + exception.getMessage());
            }
            Optional<JobExecution> running = findRunningIngestExecution();
            if (running.isPresent()) {
                JobExecution execution = running.get();
                return TransactionRecollectResult.alreadyRunning(execution.getId(),
                        "적재 Job이 실행 중입니다 · job=" + execution.getJobInstance().getJobName()
                                + " · jobExecutionId=" + execution.getId());
            }
            String activeRunKey = activePipelineRunKey;
            if (activeRunKey != null) {
                return TransactionRecollectResult.alreadyRunning(null,
                        "적재 파이프라인이 진행 중입니다 · runKey=" + activeRunKey);
            }
            JobExecution execution = launcher.run(transactionJob, parameters);
            launchedExecutionIds.add(execution.getId());
            log.info("[batch-recollect] 실거래 재수집 시작 · trigger={} · runKey={} · lawdCodes={} · fromYm={} · toYm={}"
                            + " · jobExecutionId={}",
                    trigger, runKey, lawdCodesValue, fromYm, toYm, execution.getId());
            return TransactionRecollectResult.started(runKey, execution.getId(),
                    "실거래 재수집을 시작했습니다 · runKey=" + runKey + " · jobExecutionId=" + execution.getId());
        } catch (JobExecutionAlreadyRunningException exception) {
            return TransactionRecollectResult.alreadyRunning(null, "실거래 Job이 이미 실행 중입니다.");
        } catch (JobInstanceAlreadyCompleteException | JobRestartException | JobParametersInvalidException exception) {
            log.warn("[batch-recollect] 실거래 재수집 시작 거절 · trigger={} · {}",
                    trigger, exception.getClass().getSimpleName());
            return TransactionRecollectResult.invalid(TransactionRecollectResult.InvalidCause.LAUNCH_REJECTED,
                    "실거래 재수집을 시작하지 못했습니다 · " + exception.getMessage());
        } finally {
            lock.unlock();
        }
    }

    /**
     * 파이프라인 전용 스레드에서 실행한다. 아파트 Job 등록 결과({@code apartmentLaunch})를 기다린 뒤 진행하고, 등록이
     * 취소되면 바로 끝낸다. 끝나면(예외·인터럽트 포함) 파이프라인 진행 표시를 지운다.
     */
    private void continuePipeline(
            String runKey,
            CompletableFuture<Long> apartmentLaunch,
            Job transactionJob,
            JobParameters transactionParameters,
            PipelineTrigger trigger
    ) {
        try {
            long apartmentExecutionId;
            try {
                apartmentExecutionId = apartmentLaunch.get();
            } catch (CancellationException | ExecutionException exception) {
                // 아파트 Job 등록이 거절됐다. 요청 스레드가 결과를 이미 돌려줬다.
                return;
            }
            JobExecution apartment = awaitFinished(apartmentExecutionId);
            BatchStatus apartmentStatus = apartment.getStatus();
            if (apartmentStatus == BatchStatus.FAILED) {
                List<String> failedPartitions = failedApartmentPartitions(apartment);
                if (completedApartmentPartitionCount(apartment) == 0) {
                    // 2026-10-21 사용자 결정 D3: 모든 Partition 실패(Partition 단계 전 실패 포함)면 실거래를 실행하지 않는다.
                    // 키 누락·K-apt 전면 장애처럼 전체가 실패한 날 실거래 API 호출만 소모하지 않기 위해서다.
                    log.warn("[batch-pipeline] 아파트 Job의 모든 Partition이 실패해 실거래 Job을 실행하지 않습니다 · runKey={}"
                                    + " · 실패 Partition={}",
                            runKey, failedPartitions);
                    return;
                }
                // 2026-10-21 승인: 일부 구 실패여도 실거래는 갱신한다(실패 구는 이전 아파트 데이터로 매칭된다).
                log.warn("[batch-pipeline] 아파트 Job 실패 Partition이 있지만 실거래 Job을 실행합니다 · runKey={} · 실패 Partition={}",
                        runKey, failedPartitions);
            } else if (apartmentStatus != BatchStatus.COMPLETED) {
                log.warn("[batch-pipeline] 아파트 Job이 {}로 끝나 실거래 Job을 실행하지 않습니다 · runKey={}",
                        apartmentStatus, runKey);
                return;
            }
            Long transactionExecutionId = launchPipelineTransaction(runKey, transactionJob, transactionParameters);
            if (transactionExecutionId == null) {
                return;
            }
            JobExecution transaction = awaitFinished(transactionExecutionId);
            log.info("[batch-pipeline] 종료 · trigger={} · runKey={} · 아파트={} · 실거래={}",
                    trigger, runKey, apartmentStatus, transaction.getStatus());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            log.warn("[batch-pipeline] 파이프라인 대기가 중단되었습니다(서버 종료 등) · runKey={}", runKey);
        } catch (RuntimeException exception) {
            log.error("[batch-pipeline] 파이프라인 진행 중 오류 · runKey={} · {}",
                    runKey, exception.getClass().getSimpleName());
        } finally {
            lock.lock();
            try {
                if (runKey.equals(activePipelineRunKey)) {
                    activePipelineRunKey = null;
                }
            } finally {
                lock.unlock();
            }
        }
    }

    /** 파이프라인의 실거래 Job 등록. 잠금 안에서 실행 중 검사 후 등록한다. 등록하지 못하면 null. */
    private Long launchPipelineTransaction(String runKey, Job transactionJob, JobParameters parameters) {
        lock.lock();
        try {
            Optional<JobExecution> running = findRunningIngestExecution();
            if (running.isPresent()) {
                JobExecution execution = running.get();
                log.warn("[batch-pipeline] 다른 적재 Job이 실행 중이라 실거래 Job을 실행하지 않습니다 · runKey={} · job={}"
                                + " · jobExecutionId={}",
                        runKey, execution.getJobInstance().getJobName(), execution.getId());
                return null;
            }
            JobExecution execution = launcher.run(transactionJob, parameters);
            launchedExecutionIds.add(execution.getId());
            log.info("[batch-pipeline] 실거래 Job 시작 · runKey={} · jobExecutionId={}", runKey, execution.getId());
            return execution.getId();
        } catch (JobExecutionAlreadyRunningException | JobInstanceAlreadyCompleteException | JobRestartException
                 | JobParametersInvalidException exception) {
            log.warn("[batch-pipeline] 실거래 Job 시작 거절 · runKey={} · {}",
                    runKey, exception.getClass().getSimpleName());
            return null;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Job 실행이 끝날 때까지 기다린다. 상태 조회가 실패하면(일시 DB 오류 등) 실행이 끝난 것으로 보지 않고 같은 간격으로 다시
     * 조회한다(163 m1). 조회 실패로 대기를 끝내면 실거래 단계가 조용히 빠지기 때문이다. 로그에는 예외 클래스와 SQLState만 남긴다.
     */
    private JobExecution awaitFinished(long jobExecutionId) throws InterruptedException {
        int consecutiveFailures = 0;
        while (true) {
            JobExecution execution;
            try {
                execution = jobExplorer.getJobExecution(jobExecutionId);
            } catch (RuntimeException exception) {
                consecutiveFailures++;
                if (consecutiveFailures == 1 || consecutiveFailures % POLL_FAILURE_LOG_INTERVAL == 0) {
                    log.warn("[batch-pipeline] 실행 상태 조회 실패, 다시 조회합니다 · jobExecutionId={} · 연속 {}회 · {} · sqlState={}",
                            jobExecutionId, consecutiveFailures, exception.getClass().getSimpleName(),
                            SqlStates.of(exception));
                }
                Thread.sleep(pipelinePollInterval.toMillis());
                continue;
            }
            if (consecutiveFailures > 0) {
                log.info("[batch-pipeline] 실행 상태 조회 복구 · jobExecutionId={} · 실패 {}회 후", jobExecutionId,
                        consecutiveFailures);
                consecutiveFailures = 0;
            }
            if (execution == null) {
                throw new IllegalStateException("실행 기록이 없습니다 · jobExecutionId=" + jobExecutionId);
            }
            if (!execution.isRunning()) {
                return execution;
            }
            Thread.sleep(pipelinePollInterval.toMillis());
        }
    }

    private static List<String> failedApartmentPartitions(JobExecution apartment) {
        return apartmentPartitions(apartment, BatchStatus.FAILED);
    }

    private static int completedApartmentPartitionCount(JobExecution apartment) {
        return apartmentPartitions(apartment, BatchStatus.COMPLETED).size();
    }

    private static List<String> apartmentPartitions(JobExecution apartment, BatchStatus status) {
        return apartment.getStepExecutions().stream()
                .filter(step -> step.getStatus() == status)
                .map(StepExecution::getStepName)
                .filter(name -> name.startsWith(APARTMENT_WORKER_STEP_PREFIX))
                .map(name -> name.substring(APARTMENT_WORKER_STEP_PREFIX.length()))
                .sorted()
                .toList();
    }

    /** 파이프라인이 진행 중(아파트·실거래 Job 실행 또는 그 사이 대기)이면 true. */
    boolean isPipelineActive() {
        return activePipelineRunKey != null;
    }

    /** 테스트용: 파이프라인 스레드가 Job 종료를 확인하는 간격(기본 2초). */
    void setPipelinePollInterval(Duration interval) {
        this.pipelinePollInterval = Objects.requireNonNull(interval);
    }

    /** 실행 중(STARTING·STARTED·STOPPING)인 적재 Job 실행. 여럿이면 id가 가장 작은 것. */
    Optional<JobExecution> findRunningIngestExecution() {
        return IngestJobNames.ALL.stream()
                .flatMap(name -> jobExplorer.findRunningJobExecutions(name).stream())
                .min(Comparator.comparing(JobExecution::getId));
    }

    /**
     * 적재 Job과 겹치면 안 되는 관리자 변경(238 아파트 병합, 207 규칙 적용·삭제·제외 생성·해제, 226 재연결)을 실행·재시작과 같은
     * 잠금 안에서 실행한다. 잠금을 잡은 뒤 적재 Job이 실행 중이거나 파이프라인(두 Job 사이 대기 포함)이 진행 중이면
     * {@code action}을 부르지 않고 {@link IngestJobRunningException}을 던진다. {@code action}이 끝날 때까지(트랜잭션 커밋 포함)
     * 새 실행·재시작은 잠금을 기다린다. 배치를 실행하는 인스턴스가 하나라는 전제(12.1)는 실행·재시작과 같다.
     *
     * <p>잠금은 기다리지 않는다(S15P31F104-226): 다른 스레드가 쥐고 있으면(다른 관리자 변경 실행 중, Job 등록 중) 바로
     * {@link IngestJobRunningException}이다. 관리자 변경끼리도 한 번에 하나만 실행하고 뒤 요청은 409로 끝난다. 같은 스레드의 중첩
     * 호출은 재진입한다.
     */
    public <T> T runExclusive(Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        if (!lock.tryLock()) {
            throw new IngestJobRunningException(null, "다른 적재 등록 또는 관리자 변경이 실행 중입니다");
        }
        try {
            Optional<JobExecution> running = findRunningIngestExecution();
            if (running.isPresent()) {
                JobExecution execution = running.get();
                throw new IngestJobRunningException(execution.getId(),
                        "적재 Job이 실행 중입니다 · job=" + execution.getJobInstance().getJobName()
                                + " · jobExecutionId=" + execution.getId());
            }
            String activeRunKey = activePipelineRunKey;
            if (activeRunKey != null) {
                throw new IngestJobRunningException(null, "적재 파이프라인이 진행 중입니다 · runKey=" + activeRunKey);
            }
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    /** 적재 Job이 실행 중이거나 파이프라인이 진행 중이면 true. 잠금 없이 보는 값이라 안내용으로만 쓴다. */
    public boolean isIngestActive() {
        return activePipelineRunKey != null || findRunningIngestExecution().isPresent();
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
