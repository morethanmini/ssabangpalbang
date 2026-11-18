package com.ssafy.ssabangpalbang.batch.run;

/**
 * 적재 Job 실행·재시작 요청 결과(S15P31F104-162).
 */
public enum RunStatus {

    /** 실행을 등록했다. Job은 별도 스레드에서 진행된다. */
    STARTED,
    /** 적재 Job(아파트·실거래 합쳐서)이 이미 실행 중이라 거절했다. */
    ALREADY_RUNNING,
    /** 그 runKey의 마지막 실행이 COMPLETED다. 다시 돌리려면 새 runKey로 실행한다. */
    ALREADY_COMPLETED,
    /** 그 Job 이름·runKey의 실행 기록이 없다. */
    NOT_FOUND,
    /** Job 이름·runKey·상태·파라미터가 재시작할 수 없는 값이다. */
    INVALID
}
