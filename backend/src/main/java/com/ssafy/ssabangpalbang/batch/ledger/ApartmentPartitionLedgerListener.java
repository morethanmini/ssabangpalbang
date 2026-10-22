package com.ssafy.ssabangpalbang.batch.ledger;

import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.dao.DataAccessException;

import java.util.List;

/**
 * ApartmentSyncJob 작업자 Step(Partition 1개 = lawd_code 1개)의 원장 상태 전이를 맡는다.
 * 실패 메시지에는 오류 코드·HTTP 상태·예외 클래스만 남긴다(외부 API 원본 메시지는 serviceKey URL을 담을 수 있다).
 */
public class ApartmentPartitionLedgerListener implements StepExecutionListener {

    public static final String RUN_KEY_PARAMETER = "runKey";
    public static final String LAWD_CODE_KEY = "lawdCode";
    public static final String TASK_ID_KEY = "taskId";

    private static final Logger log = LoggerFactory.getLogger(ApartmentPartitionLedgerListener.class);

    private final IngestTaskLedgerRepository ledgerRepository;

    public ApartmentPartitionLedgerListener(IngestTaskLedgerRepository ledgerRepository) {
        this.ledgerRepository = ledgerRepository;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        String runKey = runKey(stepExecution);
        String lawdCode = lawdCode(stepExecution);
        long taskId = ledgerRepository.startApartmentTask(runKey, lawdCode, stepExecution.getJobExecutionId());
        stepExecution.getExecutionContext().putLong(TASK_ID_KEY, taskId);
        log.info("[batch] 아파트 적재 시작 · runKey={} · lawdCode={}", runKey, lawdCode);
    }

    @Override
    public ExitStatus afterStep(StepExecution stepExecution) {
        String runKey = runKey(stepExecution);
        String lawdCode = lawdCode(stepExecution);
        boolean success = stepExecution.getStatus() == BatchStatus.COMPLETED;
        LedgerError error = success ? null : classify(stepExecution.getFailureExceptions());
        try {
            ledgerRepository.finishApartmentTask(
                    runKey, lawdCode, success,
                    error == null ? null : error.code(),
                    error == null ? null : error.message()
            ).ifPresent(counts -> log.info(
                    "[batch] 아파트 적재 {} · runKey={} · lawdCode={} · 수집 {} · 신규 {} · 변경 {} · 결손 {}{}",
                    success ? "완료" : "실패", runKey, lawdCode,
                    counts.fetched(), counts.inserted(), counts.updated(), counts.gap(),
                    error == null ? "" : " · " + error.code() + " " + error.message()
            ));
        } catch (DataAccessException exception) {
            log.error("[batch] 아파트 적재 원장 종료 기록 실패 · runKey={} · lawdCode={} · {}",
                    runKey, lawdCode, exception.getClass().getSimpleName());
            return ExitStatus.FAILED;
        }
        return null;
    }

    static LedgerError classify(List<Throwable> failures) {
        if (failures == null || failures.isEmpty()) {
            return new LedgerError("UNKNOWN", "실패 예외 정보가 없습니다.");
        }
        Throwable first = failures.get(0);
        for (Throwable current = first; current != null; current = nextCause(current)) {
            if (current instanceof ExternalApiException externalApiException) {
                return new LedgerError(externalApiException.getErrorCode().name(), externalApiException.getMessage());
            }
        }
        for (Throwable current = first; current != null; current = nextCause(current)) {
            if (current instanceof DataAccessException) {
                return new LedgerError("DB_ERROR", "DB 오류(exception=" + current.getClass().getSimpleName() + ")");
            }
        }
        return new LedgerError("UNKNOWN", "처리 실패(exception=" + first.getClass().getSimpleName() + ")");
    }

    private static Throwable nextCause(Throwable current) {
        Throwable cause = current.getCause();
        return cause == current ? null : cause;
    }

    private static String runKey(StepExecution stepExecution) {
        return stepExecution.getJobParameters().getString(RUN_KEY_PARAMETER);
    }

    private static String lawdCode(StepExecution stepExecution) {
        return stepExecution.getExecutionContext().getString(LAWD_CODE_KEY);
    }

    record LedgerError(String code, String message) {
    }
}
