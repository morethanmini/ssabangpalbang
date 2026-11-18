package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSyncJobConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static com.ssafy.ssabangpalbang.batch.run.IngestPipelineTestSupport.awaitPipelineIdle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 파이프라인 진행 규칙을 Batch 저장소 mock으로 확인한다(DB·Job 실행 없음): 실행기 등록 거절(163 m5), 대기 중 상태 조회 오류
 * 재시도(163 m1), 아파트 Job 전체 실패 시 실거래 미실행(2026-10-21 사용자 결정 D3).
 */
class IngestJobRunnerPipelineTest {

    private static final String RUN_KEY = "20261021_001";
    private static final String MONTH = "202609";
    private static final long APARTMENT_EXECUTION_ID = 10L;
    private static final long TRANSACTION_EXECUTION_ID = 11L;
    private static final String WORKER_PREFIX = ApartmentSyncJobConfig.WORKER_STEP_NAME + ":";

    private final JobRepository jobRepository = mock(JobRepository.class);
    private final JobExplorer jobExplorer = mock(JobExplorer.class);
    private final RunKeyGenerator runKeyGenerator = mock(RunKeyGenerator.class);
    private final Job apartmentJob = job(IngestJobNames.APARTMENT_SYNC);
    private final Job transactionJob = job(IngestJobNames.TRANSACTION_SYNC);
    private IngestPipelineExecutor pipelineExecutor;

    @BeforeEach
    void setUp() throws Exception {
        when(runKeyGenerator.next()).thenReturn(RUN_KEY);
        when(jobExplorer.findRunningJobExecutions(anyString())).thenReturn(Set.of());
        when(jobRepository.createJobExecution(eq(IngestJobNames.APARTMENT_SYNC), any()))
                .thenReturn(execution(APARTMENT_EXECUTION_ID, IngestJobNames.APARTMENT_SYNC, BatchStatus.STARTING));
        when(jobRepository.createJobExecution(eq(IngestJobNames.TRANSACTION_SYNC), any()))
                .thenReturn(execution(TRANSACTION_EXECUTION_ID, IngestJobNames.TRANSACTION_SYNC, BatchStatus.STARTING));
        when(jobExplorer.getJobExecution(TRANSACTION_EXECUTION_ID))
                .thenReturn(execution(TRANSACTION_EXECUTION_ID, IngestJobNames.TRANSACTION_SYNC, BatchStatus.COMPLETED));
    }

    @AfterEach
    void tearDown() {
        if (pipelineExecutor != null) {
            pipelineExecutor.destroy();
        }
    }

    @Test
    void 파이프라인_실행기가_등록을_거절하면_아파트_Job도_등록하지_않고_INVALID다() throws Exception {
        IngestPipelineExecutor rejecting = mock(IngestPipelineExecutor.class);
        doThrow(new TaskRejectedException("종료 중")).when(rejecting).execute(any());
        IngestJobRunner runner = runner(rejecting);

        PipelineResult result = runner.startPipeline(MONTH, MONTH, PipelineTrigger.SCHEDULE);

        assertThat(result.status()).as("STARTED가 아니다(163 m5)").isEqualTo(RunStatus.INVALID);
        assertThat(result.runKey()).isNull();
        assertThat(result.jobExecutionId()).isNull();
        assertThat(result.message()).contains("종료 중");
        verify(jobRepository, never()).createJobExecution(anyString(), any());
        assertThat(runner.isPipelineActive()).isFalse();
    }

    @Test
    void 아파트_Job_대기_중_상태_조회가_실패해도_다시_조회해_실거래_Job을_실행한다() throws Exception {
        when(jobExplorer.getJobExecution(APARTMENT_EXECUTION_ID))
                .thenThrow(new CannotGetJdbcConnectionException("연결 실패"))
                .thenThrow(new DataAccessResourceFailureException("연결 실패"))
                .thenReturn(execution(APARTMENT_EXECUTION_ID, IngestJobNames.APARTMENT_SYNC, BatchStatus.COMPLETED));
        IngestJobRunner runner = runner(realExecutor());

        PipelineResult result = runner.startPipeline(MONTH, MONTH, PipelineTrigger.MANUAL);
        awaitPipelineIdle(runner);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        verify(jobExplorer, times(3)).getJobExecution(APARTMENT_EXECUTION_ID);
        verify(jobRepository).createJobExecution(eq(IngestJobNames.TRANSACTION_SYNC), any());
    }

    @Test
    void 아파트_Job의_모든_Partition이_실패하면_실거래_Job을_실행하지_않는다() throws Exception {
        JobExecution apartment = execution(APARTMENT_EXECUTION_ID, IngestJobNames.APARTMENT_SYNC, BatchStatus.FAILED);
        apartment.createStepExecution(ApartmentSyncJobConfig.MANAGER_STEP_NAME).setStatus(BatchStatus.FAILED);
        apartment.createStepExecution(WORKER_PREFIX + "lawd-11680").setStatus(BatchStatus.FAILED);
        apartment.createStepExecution(WORKER_PREFIX + "lawd-11650").setStatus(BatchStatus.FAILED);
        when(jobExplorer.getJobExecution(APARTMENT_EXECUTION_ID)).thenReturn(apartment);
        IngestJobRunner runner = runner(realExecutor());

        PipelineResult result = runner.startPipeline(MONTH, MONTH, PipelineTrigger.SCHEDULE);
        awaitPipelineIdle(runner);

        assertThat(result.status()).isEqualTo(RunStatus.STARTED);
        verify(jobRepository, never()).createJobExecution(eq(IngestJobNames.TRANSACTION_SYNC), any());
    }

    @Test
    void Partition_단계_전에_실패한_아파트_Job이면_실거래_Job을_실행하지_않는다() throws Exception {
        JobExecution apartment = execution(APARTMENT_EXECUTION_ID, IngestJobNames.APARTMENT_SYNC, BatchStatus.FAILED);
        apartment.createStepExecution(ApartmentSyncJobConfig.MANAGER_STEP_NAME).setStatus(BatchStatus.FAILED);
        when(jobExplorer.getJobExecution(APARTMENT_EXECUTION_ID)).thenReturn(apartment);
        IngestJobRunner runner = runner(realExecutor());

        runner.startPipeline(MONTH, MONTH, PipelineTrigger.SCHEDULE);
        awaitPipelineIdle(runner);

        verify(jobRepository, never()).createJobExecution(eq(IngestJobNames.TRANSACTION_SYNC), any());
    }

    @Test
    void 아파트_Partition이_하나라도_완료되면_일부_실패여도_실거래_Job을_실행한다() throws Exception {
        JobExecution apartment = execution(APARTMENT_EXECUTION_ID, IngestJobNames.APARTMENT_SYNC, BatchStatus.FAILED);
        apartment.createStepExecution(WORKER_PREFIX + "lawd-11680").setStatus(BatchStatus.COMPLETED);
        apartment.createStepExecution(WORKER_PREFIX + "lawd-11650").setStatus(BatchStatus.FAILED);
        when(jobExplorer.getJobExecution(APARTMENT_EXECUTION_ID)).thenReturn(apartment);
        IngestJobRunner runner = runner(realExecutor());

        runner.startPipeline(MONTH, MONTH, PipelineTrigger.SCHEDULE);
        awaitPipelineIdle(runner);

        verify(jobRepository).createJobExecution(eq(IngestJobNames.TRANSACTION_SYNC), any());
    }

    private IngestPipelineExecutor realExecutor() {
        pipelineExecutor = new IngestPipelineExecutor();
        return pipelineExecutor;
    }

    private IngestJobRunner runner(IngestPipelineExecutor executor) {
        IngestJobRunner runner = new IngestJobRunner(
                List.of(apartmentJob, transactionJob),
                jobRepository,
                jobExplorer,
                mock(BatchMetadataQueryRepository.class),
                runKeyGenerator,
                executor
        );
        runner.setPipelinePollInterval(Duration.ofMillis(10));
        return runner;
    }

    private static Job job(String name) {
        Job job = mock(Job.class);
        when(job.getName()).thenReturn(name);
        when(job.isRestartable()).thenReturn(true);
        when(job.getJobParametersValidator()).thenReturn(parameters -> {
        });
        return job;
    }

    private static JobExecution execution(long id, String jobName, BatchStatus status) {
        JobExecution execution = new JobExecution(new JobInstance(id, jobName), id, new JobParameters());
        execution.setStatus(status);
        return execution;
    }
}
