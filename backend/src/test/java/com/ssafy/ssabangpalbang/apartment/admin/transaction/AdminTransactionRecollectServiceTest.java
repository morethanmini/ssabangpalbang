package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.TransactionRecollectRequest;
import com.ssafy.ssabangpalbang.batch.BatchIngestProperties;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.PipelineTrigger;
import com.ssafy.ssabangpalbang.batch.run.RunStatus;
import com.ssafy.ssabangpalbang.batch.run.TransactionRecollectResult;
import com.ssafy.ssabangpalbang.batch.run.TransactionRecollectResult.InvalidCause;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-207 재수집 실패 응답(2026-10-26 검토 반영): 기간 오류만 {@code field=fromYm}, 구 코드는 {@code field=lawdCodes},
 * 실행 중 409, runKey 소진·등록 거절은 409 {@code ADMIN_TRANSACTION_RECOLLECT_REJECTED}, Job 미등록은 500.
 */
class AdminTransactionRecollectServiceTest {

    private final IngestJobRunner runner = mock(IngestJobRunner.class);
    private AdminTransactionRecollectService service;

    @BeforeEach
    void setUp() {
        BatchIngestProperties properties = new BatchIngestProperties();
        properties.setLawdCodes(List.of("11680", "11650"));
        service = new AdminTransactionRecollectService(runner, properties);
    }

    @Test
    void 기간_오류만_fromYm_필드로_알린다() {
        givenResult(invalid(InvalidCause.PERIOD));

        BusinessException exception = recollect();

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThat(exception.getData()).containsEntry("field", "fromYm");
    }

    @Test
    void 구_코드_오류는_lawdCodes_필드로_알린다() {
        givenResult(invalid(InvalidCause.LAWD_CODES));

        BusinessException exception = recollect();

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThat(exception.getData()).containsEntry("field", "lawdCodes");
    }

    @Test
    void runKey_소진과_등록_거절은_409_재수집_거절이고_원인을_담는다() {
        givenResult(invalid(InvalidCause.RUN_KEY_EXHAUSTED));
        BusinessException exhausted = recollect();
        givenResult(invalid(InvalidCause.LAUNCH_REJECTED));
        BusinessException rejected = recollect();

        assertThat(exhausted.getErrorCode()).isEqualTo(ErrorCode.ADMIN_TRANSACTION_RECOLLECT_REJECTED);
        assertThat(exhausted.getData()).containsEntry("cause", "RUN_KEY_EXHAUSTED");
        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.ADMIN_TRANSACTION_RECOLLECT_REJECTED);
        assertThat(rejected.getData()).containsEntry("cause", "LAUNCH_REJECTED");
    }

    @Test
    void Job_미등록은_500이고_실행_중은_409다() {
        givenResult(invalid(InvalidCause.JOB_NOT_REGISTERED));
        BusinessException notRegistered = recollect();
        givenResult(new TransactionRecollectResult(RunStatus.ALREADY_RUNNING, null, null, "실행 중", null));
        BusinessException running = recollect();

        assertThat(notRegistered.getErrorCode()).isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR);
        assertThat(running.getErrorCode()).isEqualTo(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING);
    }

    @Test
    void 수집_설정_밖_구는_러너를_부르기_전에_lawdCodes_400이다() {
        Throwable thrown = catchThrowable(() -> service.recollect(
                new TransactionRecollectRequest(List.of("26110"), "202107", "202112")
        ));

        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.getData()).containsEntry("field", "lawdCodes"));
    }

    private void givenResult(TransactionRecollectResult result) {
        when(runner.startTransactionRecollect(anyList(), anyString(), anyString(), eq(PipelineTrigger.ADMIN_RECOLLECT)))
                .thenReturn(result);
    }

    private BusinessException recollect() {
        Throwable thrown = catchThrowable(() -> service.recollect(
                new TransactionRecollectRequest(List.of("11680"), "202107", "202112")
        ));
        assertThat(thrown).isInstanceOf(BusinessException.class);
        return (BusinessException) thrown;
    }

    private static TransactionRecollectResult invalid(InvalidCause cause) {
        return new TransactionRecollectResult(RunStatus.INVALID, null, null, "거절 사유", cause);
    }
}
