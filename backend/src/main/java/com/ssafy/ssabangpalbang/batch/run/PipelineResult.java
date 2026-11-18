package com.ssafy.ssabangpalbang.batch.run;

import java.util.Objects;

/**
 * 적재 파이프라인 시작 결과(S15P31F104-163).
 *
 * @param status         {@code STARTED}·{@code ALREADY_RUNNING}·{@code INVALID} 중 하나
 * @param runKey         {@code STARTED}면 새 runKey. 그 밖에는 null
 * @param jobExecutionId {@code STARTED}면 등록한 아파트 Job 실행, {@code ALREADY_RUNNING}이면 실행 중인 실행의 id
 *                       (파이프라인이 두 Job 사이를 기다리는 중이거나, 아파트 Job 등록 단계에서 Spring Batch가 거절한 경우
 *                       ({@code JobExecutionAlreadyRunningException})에는 null). 그 밖에는 null
 * @param message        운영자용 한국어 설명(비밀값 없음)
 */
public record PipelineResult(RunStatus status, String runKey, Long jobExecutionId, String message) {

    public PipelineResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(message, "message");
    }

    static PipelineResult started(String runKey, long apartmentJobExecutionId, String message) {
        return new PipelineResult(RunStatus.STARTED, runKey, apartmentJobExecutionId, message);
    }

    static PipelineResult alreadyRunning(Long jobExecutionId, String message) {
        return new PipelineResult(RunStatus.ALREADY_RUNNING, null, jobExecutionId, message);
    }

    static PipelineResult invalid(String message) {
        return new PipelineResult(RunStatus.INVALID, null, null, message);
    }
}
