package com.ssafy.ssabangpalbang.batch.apartment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import com.ssafy.ssabangpalbang.batch.BatchIngestProperties;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.JobParametersValidator;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.retry.RetryCallback;
import org.springframework.retry.RetryContext;
import org.springframework.retry.RetryListener;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.policy.SimpleRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * ApartmentSyncJob(S15P31F104-158): lawd_code별 Partition에서 K-apt 단지목록 → 기본·상세·좌표 → apartment UPSERT.
 *
 * <ul>
 *   <li>Job 이름 {@code apartmentSyncJob}, identifying 파라미터 {@code runKey}(yyyyMMdd_NNN). 실행 경로는 163.</li>
 *   <li>Partition은 {@link SyncTaskExecutor}로 순차 실행한다(공공데이터 호출 한도·간격 준수).
 *       한 Partition이 실패해도 나머지는 실행되고, Job은 FAILED로 끝난다.</li>
 *   <li>외부 API 일시 장애는 호출 단위로 재시도한다. Chunk 단위 재시도는 Chunk 전체의 외부 호출을
 *       다시 하게 되므로 쓰지 않는다.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(BatchIngestProperties.class)
public class ApartmentSyncJobConfig {

    public static final String JOB_NAME = "apartmentSyncJob";
    public static final String MANAGER_STEP_NAME = "apartmentSyncManagerStep";
    public static final String WORKER_STEP_NAME = "apartmentSyncWorkerStep";

    private static final Logger log = LoggerFactory.getLogger(ApartmentSyncJobConfig.class);
    private static final String RUN_KEY_PATTERN = "\\d{8}_\\d{3}";

    @Bean
    public Job apartmentSyncJob(JobRepository jobRepository, Step apartmentSyncManagerStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .validator(runKeyValidator())
                .start(apartmentSyncManagerStep)
                .build();
    }

    @Bean
    public Step apartmentSyncManagerStep(
            JobRepository jobRepository,
            ApartmentLawdPartitioner apartmentLawdPartitioner,
            Step apartmentSyncWorkerStep
    ) {
        return new StepBuilder(MANAGER_STEP_NAME, jobRepository)
                .partitioner(WORKER_STEP_NAME, apartmentLawdPartitioner)
                .step(apartmentSyncWorkerStep)
                .taskExecutor(new SyncTaskExecutor())
                .build();
    }

    @Bean
    public Step apartmentSyncWorkerStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            BatchIngestProperties properties,
            ApartmentListItemReader apartmentListItemReader,
            ApartmentSyncProcessor apartmentSyncProcessor,
            ApartmentSyncWriter apartmentSyncWriter,
            ApartmentPartitionLedgerListener apartmentPartitionLedgerListener
    ) {
        return new StepBuilder(WORKER_STEP_NAME, jobRepository)
                .<AptListItem, ApartmentSyncItem>chunk(properties.getApartment().getChunkSize(), transactionManager)
                .reader(apartmentListItemReader)
                .processor(apartmentSyncProcessor)
                .writer(apartmentSyncWriter)
                .listener(apartmentPartitionLedgerListener)
                .build();
    }

    @Bean
    @StepScope
    public ApartmentLawdPartitioner apartmentLawdPartitioner(
            IngestTaskLedgerRepository ledgerRepository,
            BatchIngestProperties properties,
            @Value("#{jobParameters['runKey']}") String runKey
    ) {
        return new ApartmentLawdPartitioner(ledgerRepository, properties.getLawdCodes(), runKey);
    }

    @Bean
    @StepScope
    public ApartmentListItemReader apartmentListItemReader(
            AptListClient listClient,
            @Qualifier("apartmentSyncRetryTemplate") RetryTemplate retryTemplate,
            @Value("#{stepExecutionContext['lawdCode']}") String lawdCode
    ) {
        return new ApartmentListItemReader(listClient, retryTemplate, lawdCode);
    }

    @Bean
    public ApartmentSyncProcessor apartmentSyncProcessor(
            AptBasisInfoClient basisInfoClient,
            KakaoGeocodingClient geocodingClient,
            ApartmentSnapshotRepository snapshotRepository,
            @Qualifier("apartmentSyncRetryTemplate") RetryTemplate retryTemplate
    ) {
        return new ApartmentSyncProcessor(basisInfoClient, geocodingClient, snapshotRepository, retryTemplate);
    }

    @Bean
    public ApartmentSyncWriter apartmentSyncWriter(
            JdbcTemplate jdbcTemplate,
            IngestGapRepository gapRepository,
            IngestTaskLedgerRepository ledgerRepository,
            ObjectMapper objectMapper
    ) {
        return new ApartmentSyncWriter(jdbcTemplate, gapRepository, ledgerRepository, objectMapper);
    }

    @Bean
    public ApartmentPartitionLedgerListener apartmentPartitionLedgerListener(
            IngestTaskLedgerRepository ledgerRepository
    ) {
        return new ApartmentPartitionLedgerListener(ledgerRepository);
    }

    @Bean
    @Qualifier("apartmentSyncRetryTemplate")
    public RetryTemplate apartmentSyncRetryTemplate(BatchIngestProperties properties) {
        return externalApiRetryTemplate(
                properties.getApartment().getRetryLimit(), properties.getApartment().getRetryBackoffMs()
        );
    }

    public static RetryTemplate externalApiRetryTemplate(int maxAttempts) {
        return externalApiRetryTemplate(maxAttempts, 0);
    }

    /**
     * 일시 장애(타임아웃·5xx·429·네트워크, {@link ExternalApiException#isRetryable()})만 재시도한다.
     * {@code maxAttempts}는 첫 호출을 포함한 최대 시도 횟수다. 재시도 전에 {@code backoffMs}부터 2배씩 늘려 기다린다.
     */
    public static RetryTemplate externalApiRetryTemplate(int maxAttempts, long backoffMs) {
        SimpleRetryPolicy policy = new SimpleRetryPolicy(Math.max(1, maxAttempts)) {
            @Override
            public boolean canRetry(RetryContext context) {
                Throwable last = context.getLastThrowable();
                boolean retryable = last == null
                        || (last instanceof ExternalApiException exception && exception.isRetryable());
                return retryable && super.canRetry(context);
            }
        };
        RetryTemplate retryTemplate = new RetryTemplate();
        retryTemplate.setRetryPolicy(policy);
        if (backoffMs > 0) {
            ExponentialBackOffPolicy backOffPolicy = new ExponentialBackOffPolicy();
            backOffPolicy.setInitialInterval(backoffMs);
            backOffPolicy.setMultiplier(2.0);
            retryTemplate.setBackOffPolicy(backOffPolicy);
        }
        retryTemplate.registerListener(new RetryListener() {
            @Override
            public <T, E extends Throwable> void onError(
                    RetryContext context,
                    RetryCallback<T, E> callback,
                    Throwable throwable
            ) {
                // 원본 예외 메시지는 남기지 않는다(serviceKey URL 포함 가능). ExternalApiException 메시지는 안전하다.
                String reason = throwable instanceof ExternalApiException exception
                        ? exception.getMessage() : throwable.getClass().getSimpleName();
                log.warn("[batch] 외부 API 호출 실패 {}/{} · {}", context.getRetryCount(), maxAttempts, reason);
            }
        });
        return retryTemplate;
    }

    private static JobParametersValidator runKeyValidator() {
        return parameters -> {
            String runKey = parameters == null ? null : parameters.getString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER);
            if (runKey == null || !runKey.matches(RUN_KEY_PATTERN)) {
                throw new JobParametersInvalidException("runKey(yyyyMMdd_NNN) 파라미터가 필요합니다.");
            }
        };
    }
}
