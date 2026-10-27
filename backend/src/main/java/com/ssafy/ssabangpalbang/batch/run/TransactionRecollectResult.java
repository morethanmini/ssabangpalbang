package com.ssafy.ssabangpalbang.batch.run;

import java.util.Objects;

/**
 * 실거래 원문 보완 재수집 시작 결과(S15P31F104-207, {@link IngestJobRunner#startTransactionRecollect}).
 *
 * @param status         {@code STARTED}·{@code ALREADY_RUNNING}·{@code INVALID} 중 하나
 * @param runKey         {@code STARTED}면 새 runKey. 그 밖에는 null
 * @param jobExecutionId {@code STARTED}면 등록한 실거래 Job 실행 id, {@code ALREADY_RUNNING}이면 실행 중인 실행 id(파이프라인이
 *                       두 Job 사이를 기다리는 중이거나 다른 등록·관리자 변경이 잠금을 쥐고 있으면 null). 그 밖에는 null
 * @param message        운영자용 한국어 설명(비밀값 없음)
 * @param cause          {@code INVALID}의 원인(호출자가 응답 필드·코드를 고른다). 그 밖에는 null
 */
public record TransactionRecollectResult(
        RunStatus status,
        String runKey,
        Long jobExecutionId,
        String message,
        InvalidCause cause
) {

    public TransactionRecollectResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(message, "message");
        if (status == RunStatus.INVALID) {
            Objects.requireNonNull(cause, "cause");
        }
    }

    /** {@code INVALID}의 원인. */
    public enum InvalidCause {
        /** 계약월 기간이 비었거나 실거래 Job 기간 검증을 통과하지 못했다. */
        PERIOD,
        /** 시군구 코드 목록이 비었거나 형식이 다르다. */
        LAWD_CODES,
        /** 오늘 runKey를 모두 썼다(하루 999회). */
        RUN_KEY_EXHAUSTED,
        /** 실거래 Job이 등록돼 있지 않다(서버 설정 문제). */
        JOB_NOT_REGISTERED,
        /** Spring Batch가 실행 등록을 거절했다. */
        LAUNCH_REJECTED
    }

    static TransactionRecollectResult started(String runKey, long jobExecutionId, String message) {
        return new TransactionRecollectResult(RunStatus.STARTED, runKey, jobExecutionId, message, null);
    }

    static TransactionRecollectResult alreadyRunning(Long jobExecutionId, String message) {
        return new TransactionRecollectResult(RunStatus.ALREADY_RUNNING, null, jobExecutionId, message, null);
    }

    static TransactionRecollectResult invalid(InvalidCause cause, String message) {
        return new TransactionRecollectResult(RunStatus.INVALID, null, null, message, cause);
    }
}
