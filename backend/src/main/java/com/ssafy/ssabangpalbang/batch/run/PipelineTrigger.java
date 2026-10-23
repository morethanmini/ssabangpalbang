package com.ssafy.ssabangpalbang.batch.run;

/**
 * 적재 파이프라인을 시작한 경로(S15P31F104-163). 로그 구분용이며 JobParameters에는 넣지 않는다.
 */
public enum PipelineTrigger {

    /** {@code IngestScheduler} 정기 실행 */
    SCHEDULE,
    /** {@code POST /internal/v1/batch/pipelines} */
    MANUAL
}
