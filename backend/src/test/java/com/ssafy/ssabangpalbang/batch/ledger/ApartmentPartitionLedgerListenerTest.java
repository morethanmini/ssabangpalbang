package com.ssafy.ssabangpalbang.batch.ledger;

import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener.LedgerError;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.ItemStreamException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApartmentPartitionLedgerListenerTest {

    private static final String RUN_KEY = "20261021_001";
    private static final String LAWD_CODE = "11680";

    private static final String LEAKY_MESSAGE =
            "I/O error on GET request for \"https://apis.data.go.kr/x?serviceKey=SECRET-KEY\": Read timed out";

    @Test
    void 외부_API_예외는_오류_코드와_안전한_메시지를_쓴다() {
        ExternalApiException exception = ExternalApiException.from(
                ErrorCode.LIST_FETCH_FAILED, "단지목록 API", new ResourceAccessException(LEAKY_MESSAGE)
        );

        LedgerError error = ApartmentPartitionLedgerListener.classify(
                List.of(new ItemStreamException("open 실패", exception))
        );

        assertThat(error.code()).isEqualTo("LIST_FETCH_FAILED");
        assertThat(error.message()).doesNotContain("serviceKey").doesNotContain("SECRET-KEY");
    }

    @Test
    void DB_예외는_DB_ERROR와_예외_클래스만_쓴다() {
        LedgerError error = ApartmentPartitionLedgerListener.classify(
                List.of(new DataIntegrityViolationException("value too long: 비공개 값"))
        );

        assertThat(error.code()).isEqualTo("DB_ERROR");
        assertThat(error.message()).contains("DataIntegrityViolationException").doesNotContain("비공개");
    }

    @Test
    void 분류할_수_없는_예외는_UNKNOWN과_예외_클래스만_쓴다() {
        LedgerError error = ApartmentPartitionLedgerListener.classify(
                List.of(new ResourceAccessException(LEAKY_MESSAGE))
        );

        assertThat(error.code()).isEqualTo("UNKNOWN");
        assertThat(error.message()).isEqualTo("처리 실패(exception=ResourceAccessException)");
    }

    @Test
    void 아파트_원장_DONE_기록이_DB_오류면_Step을_FAILED로_바꾸고_원장을_FAILED_DB_ERROR로_다시_기록한다() {
        IngestTaskLedgerRepository repository = mock(IngestTaskLedgerRepository.class);
        DataAccessResourceFailureException failure = new DataAccessResourceFailureException("연결 끊김");
        when(repository.finishApartmentTask(eq(RUN_KEY), eq(LAWD_CODE), eq(true), any(), any())).thenThrow(failure);
        StepExecution step = completedStep();

        ExitStatus exitStatus = new ApartmentPartitionLedgerListener(repository).afterStep(step);

        assertThat(exitStatus).isEqualTo(ExitStatus.FAILED);
        assertThat(step.getStatus()).as("Job이 FAILED가 되어 재시작할 수 있어야 한다(164-D)").isEqualTo(BatchStatus.FAILED);
        assertThat(step.getFailureExceptions()).containsExactly(failure);
        verify(repository).finishApartmentTask(RUN_KEY, LAWD_CODE, false, "DB_ERROR",
                ApartmentPartitionLedgerListener.LEDGER_FINISH_FAILED_MESSAGE);
    }

    @Test
    void 실거래_원장_종료_기록과_FAILED_재기록이_모두_실패해도_예외_없이_Step을_FAILED로_바꾼다() {
        IngestTaskLedgerRepository repository = mock(IngestTaskLedgerRepository.class);
        when(repository.finishTransactionTask(any(), any(), any(), anyBoolean(), any(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("연결 끊김"));
        StepExecution step = completedStep();
        step.getExecutionContext().putString(TransactionPartitionLedgerListener.DEAL_YM_KEY, "202609");
        step.getExecutionContext().putInt(TransactionPartitionLedgerListener.PAGE_COUNT_KEY, 2);

        ExitStatus exitStatus = new TransactionPartitionLedgerListener(repository).afterStep(step);

        assertThat(exitStatus).isEqualTo(ExitStatus.FAILED);
        assertThat(step.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(step.getFailureExceptions()).hasSize(1);
        verify(repository).finishTransactionTask(RUN_KEY, LAWD_CODE, "202609", true, 2, null, null);
        verify(repository).finishTransactionTask(RUN_KEY, LAWD_CODE, "202609", false, 2, "DB_ERROR",
                ApartmentPartitionLedgerListener.LEDGER_FINISH_FAILED_MESSAGE);
    }

    @Test
    void 원장_종료_기록이_성공하면_Step_상태를_바꾸지_않는다() {
        IngestTaskLedgerRepository repository = mock(IngestTaskLedgerRepository.class);
        when(repository.finishApartmentTask(any(), any(), anyBoolean(), any(), any())).thenReturn(Optional.empty());
        StepExecution step = completedStep();

        ExitStatus exitStatus = new ApartmentPartitionLedgerListener(repository).afterStep(step);

        assertThat(exitStatus).isNull();
        assertThat(step.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(step.getFailureExceptions()).isEmpty();
    }

    private static StepExecution completedStep() {
        JobExecution jobExecution = new JobExecution(1L, new JobParametersBuilder()
                .addString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER, RUN_KEY)
                .toJobParameters());
        StepExecution step = new StepExecution("worker", jobExecution, 2L);
        step.setStatus(BatchStatus.COMPLETED);
        step.getExecutionContext().putString(ApartmentPartitionLedgerListener.LAWD_CODE_KEY, LAWD_CODE);
        return step;
    }

    @Test
    void 오류_메시지는_1000자로_자른다() {
        assertThat(IngestTaskLedgerRepository.truncate("가".repeat(1500))).hasSize(1000);
        assertThat(IngestTaskLedgerRepository.truncate(null)).isNull();
    }
}
