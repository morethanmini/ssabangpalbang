package com.ssafy.ssabangpalbang.batch.ledger;

import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener.LedgerError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.dao.DataAccessException;

/**
 * TransactionSyncJob 작업자 Step(Partition 1개 = lawd_code × deal_ym)의 원장 상태 전이를 맡는다.
 * 오류 분류·안전한 메시지 규칙은 아파트 원장과 같다({@link ApartmentPartitionLedgerListener#classify}).
 */
public class TransactionPartitionLedgerListener implements StepExecutionListener {

    public static final String DEAL_YM_KEY = "dealYm";
    /** Reader가 조회를 마친 뒤 StepExecutionContext에 남기는 호출 페이지 수. */
    public static final String PAGE_COUNT_KEY = "pageCount";

    private static final Logger log = LoggerFactory.getLogger(TransactionPartitionLedgerListener.class);

    private final IngestTaskLedgerRepository ledgerRepository;

    public TransactionPartitionLedgerListener(IngestTaskLedgerRepository ledgerRepository) {
        this.ledgerRepository = ledgerRepository;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        String runKey = runKey(stepExecution);
        String lawdCode = lawdCode(stepExecution);
        String dealYm = dealYm(stepExecution);
        long taskId = ledgerRepository.startTransactionTask(
                runKey, lawdCode, dealYm, stepExecution.getJobExecutionId()
        );
        ExecutionContext context = stepExecution.getExecutionContext();
        context.putLong(ApartmentPartitionLedgerListener.TASK_ID_KEY, taskId);
        // 같은 StepExecution 컨텍스트가 재사용돼도 이전 값이 남지 않게 한다.
        context.remove(PAGE_COUNT_KEY);
        log.info("[batch] 실거래 적재 시작 · runKey={} · lawdCode={} · dealYm={}", runKey, lawdCode, dealYm);
    }

    @Override
    public ExitStatus afterStep(StepExecution stepExecution) {
        String runKey = runKey(stepExecution);
        String lawdCode = lawdCode(stepExecution);
        String dealYm = dealYm(stepExecution);
        boolean success = stepExecution.getStatus() == BatchStatus.COMPLETED;
        LedgerError error = success ? null : ApartmentPartitionLedgerListener.classify(
                stepExecution.getFailureExceptions()
        );
        ExecutionContext context = stepExecution.getExecutionContext();
        Integer pageCount = context.containsKey(PAGE_COUNT_KEY) ? context.getInt(PAGE_COUNT_KEY) : null;
        try {
            ledgerRepository.finishTransactionTask(
                    runKey, lawdCode, dealYm, success, pageCount,
                    error == null ? null : error.code(),
                    error == null ? null : error.message()
            ).ifPresent(counts -> log.info(
                    "[batch] 실거래 적재 {} · runKey={} · lawdCode={} · dealYm={} · 수집 {} · 매칭 {} · 신규 {} · 변경 {}"
                            + " · 결손 {} · 페이지 {}{}",
                    success ? "완료" : "실패", runKey, lawdCode, dealYm,
                    counts.fetched(), counts.matched(), counts.inserted(), counts.updated(),
                    counts.gap(), counts.pageCount(),
                    error == null ? "" : " · " + error.code() + " " + error.message()
            ));
        } catch (DataAccessException exception) {
            log.error("[batch] 실거래 적재 원장 종료 기록 실패 · runKey={} · lawdCode={} · dealYm={} · {}",
                    runKey, lawdCode, dealYm, exception.getClass().getSimpleName());
            return ExitStatus.FAILED;
        }
        return null;
    }

    private static String runKey(StepExecution stepExecution) {
        return stepExecution.getJobParameters().getString(ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER);
    }

    private static String lawdCode(StepExecution stepExecution) {
        return stepExecution.getExecutionContext().getString(ApartmentPartitionLedgerListener.LAWD_CODE_KEY);
    }

    private static String dealYm(StepExecution stepExecution) {
        return stepExecution.getExecutionContext().getString(DEAL_YM_KEY);
    }
}
