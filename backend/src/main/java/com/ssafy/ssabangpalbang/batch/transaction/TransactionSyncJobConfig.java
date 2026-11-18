package com.ssafy.ssabangpalbang.batch.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.batch.BatchIngestProperties;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSyncJobConfig;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.ledger.TransactionPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.JobScope;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.List;

/**
 * TransactionSyncJob(S15P31F104-160): {@code lawd_code × 계약월} Partition마다 국토부 실거래 API 전체 페이지 조회 →
 * 정규화·dedup_key·159 매처 → {@code apartment_transaction} UPSERT·결손·원장을 Chunk 트랜잭션 하나에서 기록한다.
 *
 * <ul>
 *   <li>Job 이름 {@code transactionSyncJob}, identifying 파라미터 {@code runKey}(yyyyMMdd_NNN), {@code fromYm},
 *       {@code toYm}(yyyyMM), 선택 {@code lawdCodes}(쉼표 구분, 없으면 {@code batch.ingest.lawd-codes} 전체, 207 재수집).
 *       실행 경로·runKey 생성·ApartmentSyncJob 뒤 순서 실행은 163.</li>
 *   <li>원문 보관·제외 규칙(207): Reader가 쌍둥이로 바꾸기 전 원문을 함께 넘기고, Processor가 매칭 전에 제외 규칙
 *       스냅샷(JobExecution마다 1회)을 보며, Writer가 같은 Chunk 트랜잭션에서 원문을 {@code transaction_source_record}에 보관한다.</li>
 *   <li>Partition은 {@link SyncTaskExecutor}로 순차 실행한다(공공데이터 호출 한도·간격 준수).
 *       한 Partition이 실패해도 나머지는 실행되고 Job은 FAILED로 끝난다.</li>
 *   <li>매칭 스냅샷은 JobExecution마다 한 번 만든다(@JobScope Processor가 매처를 갖는다).
 *       스냅샷을 {@code ExecutionContext}에 넣지 않는다(DB에 직렬화된다).</li>
 *   <li>마지막 Step {@code transactionGapReprocessStep}(161)이 PENDING 실거래 결손을 저장된 payload로
 *       재처리한다(API 호출 없음, docs/BATCH_INGEST.md 11절). 같은 JobExecution의 수집 Partition이 기록·재관측한
 *       결손은 뺀다({@link TransactionGapReprocessTasklet}).</li>
 *   <li>정리 SQL 전에는 실행하지 않는다(docs/BATCH_INGEST.md 7절). 실행 차단 장치는 두지 않는다(사용자 결정).</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(BatchIngestProperties.class)
public class TransactionSyncJobConfig {

    public static final String JOB_NAME = "transactionSyncJob";
    public static final String MANAGER_STEP_NAME = "transactionSyncManagerStep";
    public static final String WORKER_STEP_NAME = "transactionSyncWorkerStep";
    public static final String GAP_REPROCESS_STEP_NAME = "transactionGapReprocessStep";

    /**
     * Partition Step이 모두 성공(COMPLETED)해야 마지막 결손 재처리 Step(161)으로 넘어간다. Partition이 하나라도
     * 실패하면 Manager Step이 FAILED라 재처리 Step은 실행되지 않고 Job은 FAILED다.
     */
    @Bean
    public Job transactionSyncJob(
            JobRepository jobRepository,
            Step transactionSyncManagerStep,
            Step transactionGapReprocessStep,
            BatchIngestProperties properties,
            Clock clock
    ) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .validator(new TransactionSyncJobParametersValidator(
                        clock, properties.getTransaction().getMaxMonths()
                ))
                .start(transactionSyncManagerStep)
                .next(transactionGapReprocessStep)
                .build();
    }

    /** 묶음 트랜잭션은 재처리 서비스가 직접 연다. Step 자체는 DB 트랜잭션을 잡지 않는다. */
    @Bean
    public Step transactionGapReprocessStep(
            JobRepository jobRepository,
            TransactionGapReprocessor transactionGapReprocessor
    ) {
        return new StepBuilder(GAP_REPROCESS_STEP_NAME, jobRepository)
                .tasklet(
                        new TransactionGapReprocessTasklet(transactionGapReprocessor),
                        new ResourcelessTransactionManager()
                )
                .build();
    }

    @Bean
    public Step transactionSyncManagerStep(
            JobRepository jobRepository,
            TransactionPartitioner transactionPartitioner,
            Step transactionSyncWorkerStep
    ) {
        return new StepBuilder(MANAGER_STEP_NAME, jobRepository)
                .partitioner(WORKER_STEP_NAME, transactionPartitioner)
                .step(transactionSyncWorkerStep)
                .taskExecutor(new SyncTaskExecutor())
                .build();
    }

    @Bean
    public Step transactionSyncWorkerStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            BatchIngestProperties properties,
            TradeItemReader tradeItemReader,
            TransactionSyncProcessor transactionSyncProcessor,
            TransactionSyncWriter transactionSyncWriter,
            TransactionPartitionLedgerListener transactionPartitionLedgerListener
    ) {
        return new StepBuilder(WORKER_STEP_NAME, jobRepository)
                .<TradeReadItem, TransactionSyncItem>chunk(
                        properties.getTransaction().getChunkSize(), transactionManager
                )
                .reader(tradeItemReader)
                .processor(transactionSyncProcessor)
                .writer(transactionSyncWriter)
                .listener(transactionPartitionLedgerListener)
                .build();
    }

    @Bean
    @StepScope
    public TransactionPartitioner transactionPartitioner(
            IngestTaskLedgerRepository ledgerRepository,
            BatchIngestProperties properties,
            @Value("#{jobParameters['runKey']}") String runKey,
            @Value("#{jobParameters['fromYm']}") String fromYm,
            @Value("#{jobParameters['toYm']}") String toYm,
            @Value("#{jobParameters['lawdCodes']}") String lawdCodes
    ) {
        List<String> selected = TransactionSyncJobParametersValidator.parseLawdCodes(lawdCodes);
        return new TransactionPartitioner(
                ledgerRepository, selected == null ? properties.getLawdCodes() : selected, runKey, fromYm, toYm
        );
    }

    @Bean
    @StepScope
    public TradeItemReader tradeItemReader(
            AptTradeClient tradeClient,
            @Qualifier("transactionSyncRetryTemplate") RetryTemplate retryTemplate,
            @Value("#{stepExecutionContext['lawdCode']}") String lawdCode,
            @Value("#{stepExecutionContext['dealYm']}") String dealYm
    ) {
        return new TradeItemReader(tradeClient, retryTemplate, lawdCode, dealYm);
    }

    /**
     * JobExecution마다 매칭 스냅샷(아파트·별칭·수동 규칙 조회)과 제외 규칙 스냅샷(207, 조회 1회)을 한 번 만들어 모든
     * Partition이 함께 쓴다. 스냅샷을 만든 뒤 추가된 아파트·수동 규칙은 다음 실행부터 반영된다. 관리자 규칙 적용·제외 변경은
     * 적재 Job 실행 중에 하지 않는다({@code IngestJobRunner#runExclusive}).
     */
    @Bean
    @JobScope
    public TransactionSyncProcessor transactionSyncProcessor(
            ApartmentMatchSnapshotLoader snapshotLoader,
            IngestExclusionRuleRepository exclusionRuleRepository
    ) {
        return new TransactionSyncProcessor(
                new ApartmentMatcher(snapshotLoader.load()), exclusionRuleRepository.loadSnapshot()
        );
    }

    @Bean
    public TransactionSyncWriter transactionSyncWriter(
            TransactionUpsertRepository transactionUpsertRepository,
            IngestGapRepository gapRepository,
            IngestTaskLedgerRepository ledgerRepository,
            TransactionSourceRepository sourceRepository,
            ObjectMapper objectMapper
    ) {
        return new TransactionSyncWriter(
                transactionUpsertRepository, gapRepository, ledgerRepository, sourceRepository, objectMapper
        );
    }

    @Bean
    public TransactionPartitionLedgerListener transactionPartitionLedgerListener(
            IngestTaskLedgerRepository ledgerRepository
    ) {
        return new TransactionPartitionLedgerListener(ledgerRepository);
    }

    @Bean
    @Qualifier("transactionSyncRetryTemplate")
    public RetryTemplate transactionSyncRetryTemplate(BatchIngestProperties properties) {
        return ApartmentSyncJobConfig.externalApiRetryTemplate(
                properties.getTransaction().getRetryLimit(), properties.getTransaction().getRetryBackoffMs()
        );
    }
}
