package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.repeat.RepeatStatus;

import java.util.Objects;

/**
 * TransactionSyncJob 마지막 Step({@code transactionGapReprocessStep}, 161): PENDING 실거래 결손을
 * {@code resolved_by='BATCH'}로 재처리한다. 묶음 트랜잭션은 재처리 서비스가 직접 관리하므로 이 Step은
 * DB 트랜잭션을 열지 않는다(Resourceless 트랜잭션 관리자).
 *
 * <p>범위는 {@link ReprocessScope#allExceptJobExecution(long)}(이 Step의 JobExecution id)이다. 같은 실행의 수집
 * Partition이 방금 기록·재관측한 결손은 Job 시작 때 만든 스냅샷으로 매칭에 실패한 직후라 다시 돌려도
 * {@code retry_count}만 오르므로 뺀다. 이번 실행이 수집하지 않은 월의 결손 등 나머지 PENDING 결손은 처리한다.
 * 한계: Job 시작 뒤 커밋된 수동 규칙·아파트는 이번 실행의 수집 결손에는 다음 실행에서 반영된다
 * ({@link TransactionGapReprocessor} 설명 참고).
 *
 * <p>결과는 StepExecution에 남긴다: {@code readCount}=대상, {@code writeCount}=해결, {@code filterCount}=여전히 실패,
 * {@code readSkipCount}=건너뜀, 그리고 ExecutionContext {@code gapReprocess.*}에 다섯 값 전부.
 * 묶음 오류로 중단되면 예외를 던져 Step·Job을 {@code FAILED}로 만든다(이미 커밋된 묶음은 유지).
 */
public class TransactionGapReprocessTasklet implements Tasklet {

    static final String CONTEXT_PREFIX = "gapReprocess.";

    private final TransactionGapReprocessor reprocessor;

    public TransactionGapReprocessTasklet(TransactionGapReprocessor reprocessor) {
        this.reprocessor = Objects.requireNonNull(reprocessor);
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        StepExecution stepExecution = chunkContext.getStepContext().getStepExecution();
        long jobExecutionId = Objects.requireNonNull(stepExecution.getJobExecutionId(), "jobExecutionId");
        ReprocessResult result = reprocessor.reprocess(
                ReprocessScope.allExceptJobExecution(jobExecutionId), TransactionGapReprocessor.RESOLVED_BY_BATCH
        );

        ExecutionContext context = stepExecution.getExecutionContext();
        context.putInt(CONTEXT_PREFIX + "targeted", result.targeted());
        context.putInt(CONTEXT_PREFIX + "resolved", result.resolved());
        context.putInt(CONTEXT_PREFIX + "stillFailed", result.stillFailed());
        context.putInt(CONTEXT_PREFIX + "skipped", result.skipped());
        context.putInt(CONTEXT_PREFIX + "failedWithError", result.failedWithError());
        context.putInt(CONTEXT_PREFIX + "excluded", result.excluded());

        if (result.hasError()) {
            throw new IllegalStateException(
                    "결손 재처리 묶음이 오류로 롤백돼 중단했습니다(failedWithError=" + result.failedWithError()
                            + ", resolved=" + result.resolved() + "). 이미 커밋된 묶음은 유지됩니다."
            );
        }
        for (int count = 0; count < result.targeted(); count++) {
            contribution.incrementReadCount();
        }
        contribution.incrementWriteCount(result.resolved());
        contribution.incrementFilterCount(result.stillFailed());
        contribution.incrementReadSkipCount(result.skipped());
        return RepeatStatus.FINISHED;
    }
}
