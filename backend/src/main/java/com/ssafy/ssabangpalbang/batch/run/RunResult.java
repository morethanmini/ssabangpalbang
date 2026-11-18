package com.ssafy.ssabangpalbang.batch.run;

import java.util.Objects;

/**
 * 적재 Job 실행·재시작 결과.
 *
 * @param status         결과 상태
 * @param jobExecutionId {@code STARTED}면 새 실행의 id(항상 있음). {@code ALREADY_RUNNING}이면 실행 중인 실행의 id인데,
 *                       파이프라인이 두 Job 사이를 기다리는 중이거나 Spring Batch가 등록 단계에서 거절한 경우
 *                       ({@code JobExecutionAlreadyRunningException})에는 null이다. {@code ALREADY_COMPLETED}면 완료된 마지막
 *                       실행의 id이며 등록 단계에서 거절된 경우({@code JobInstanceAlreadyCompleteException})에는 null이다.
 *                       그 밖에는 null
 * @param message        운영자용 한국어 설명(비밀값 없음)
 */
public record RunResult(RunStatus status, Long jobExecutionId, String message) {

    public RunResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(message, "message");
    }

    static RunResult started(long jobExecutionId, String message) {
        return new RunResult(RunStatus.STARTED, jobExecutionId, message);
    }

    static RunResult alreadyRunning(Long jobExecutionId, String message) {
        return new RunResult(RunStatus.ALREADY_RUNNING, jobExecutionId, message);
    }

    static RunResult alreadyCompleted(Long jobExecutionId, String message) {
        return new RunResult(RunStatus.ALREADY_COMPLETED, jobExecutionId, message);
    }

    static RunResult notFound(String message) {
        return new RunResult(RunStatus.NOT_FOUND, null, message);
    }

    static RunResult invalid(String message) {
        return new RunResult(RunStatus.INVALID, null, message);
    }
}
