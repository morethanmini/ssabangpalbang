package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.batch.test.MetaDataInstanceFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-161 마지막 Step: 이 JobExecution의 수집 결손을 뺀 전체 범위·{@code BATCH}로 호출하고, 집계를
 * StepExecution에 남기며, 묶음 오류면 Step을 실패시킨다.
 */
class TransactionGapReprocessTaskletTest {

    private TransactionGapReprocessor reprocessor;
    private StepExecution stepExecution;
    private StepContribution contribution;
    private ChunkContext chunkContext;

    @BeforeEach
    void setUp() {
        reprocessor = mock(TransactionGapReprocessor.class);
        stepExecution = MetaDataInstanceFactory.createStepExecution();
        contribution = stepExecution.createStepContribution();
        chunkContext = new ChunkContext(new StepContext(stepExecution));
    }

    @Test
    void 이_JobExecution의_수집_결손을_뺀_범위를_BATCH로_재처리하고_집계를_StepExecution에_남긴다() {
        ReprocessScope scope = ReprocessScope.allExceptJobExecution(stepExecution.getJobExecutionId());
        when(reprocessor.reprocess(scope, "BATCH")).thenReturn(new ReprocessResult(5, 3, 1, 1, 0));

        RepeatStatus status = new TransactionGapReprocessTasklet(reprocessor).execute(contribution, chunkContext);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
        verify(reprocessor).reprocess(scope, "BATCH");
        verify(reprocessor, never()).reprocess(eq(ReprocessScope.all()), anyString());
        assertThat(contribution.getReadCount()).isEqualTo(5);
        assertThat(contribution.getWriteCount()).isEqualTo(3);
        assertThat(contribution.getFilterCount()).isEqualTo(1);
        assertThat(contribution.getReadSkipCount()).isEqualTo(1);
        assertThat(stepExecution.getExecutionContext().getInt("gapReprocess.targeted")).isEqualTo(5);
        assertThat(stepExecution.getExecutionContext().getInt("gapReprocess.resolved")).isEqualTo(3);
        assertThat(stepExecution.getExecutionContext().getInt("gapReprocess.stillFailed")).isEqualTo(1);
        assertThat(stepExecution.getExecutionContext().getInt("gapReprocess.skipped")).isEqualTo(1);
        assertThat(stepExecution.getExecutionContext().getInt("gapReprocess.failedWithError")).isZero();
    }

    @Test
    void 묶음_오류로_중단되면_예외로_Step을_실패시키고_집계는_ExecutionContext에_남긴다() {
        when(reprocessor.reprocess(ReprocessScope.allExceptJobExecution(stepExecution.getJobExecutionId()), "BATCH"))
                .thenReturn(new ReprocessResult(4, 2, 0, 0, 2));

        assertThatThrownBy(() -> new TransactionGapReprocessTasklet(reprocessor).execute(contribution, chunkContext))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("failedWithError=2");
        assertThat(stepExecution.getExecutionContext().getInt("gapReprocess.failedWithError")).isEqualTo(2);
        assertThat(stepExecution.getExecutionContext().getInt("gapReprocess.resolved")).isEqualTo(2);
    }
}
