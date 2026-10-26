package com.ssafy.ssabangpalbang.batch.run;

/**
 * 적재 파이프라인을 시작한 경로(S15P31F104-163). 로그 구분용이며 JobParameters에는 넣지 않는다.
 */
public enum PipelineTrigger {

    /** {@code IngestScheduler} 정기 실행 */
    SCHEDULE,
    /** {@code POST /internal/v1/batch/pipelines} */
    MANUAL,
    /** 관리자 원문 보완 재수집 {@code POST /api/v1/admin/apartment/transactions/recollect}(S15P31F104-207, 실거래 Job만) */
    ADMIN_RECOLLECT
}
