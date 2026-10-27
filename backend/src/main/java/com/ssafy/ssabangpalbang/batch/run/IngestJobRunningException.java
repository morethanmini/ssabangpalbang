package com.ssafy.ssabangpalbang.batch.run;

/**
 * {@link IngestJobRunner#runExclusive}가 적재 Job 실행 중·파이프라인 진행 중이라 작업을 실행하지 않았을 때 던진다
 * (S15P31F104-238). 메시지에는 Job 이름·실행 id·runKey만 담는다.
 */
public class IngestJobRunningException extends RuntimeException {

    private final Long jobExecutionId;

    public IngestJobRunningException(Long jobExecutionId, String message) {
        super(message);
        this.jobExecutionId = jobExecutionId;
    }

    /** 실행 중인 적재 Job 실행 id. 파이프라인이 두 Job 사이에서 대기 중이면 null. */
    public Long getJobExecutionId() {
        return jobExecutionId;
    }
}
