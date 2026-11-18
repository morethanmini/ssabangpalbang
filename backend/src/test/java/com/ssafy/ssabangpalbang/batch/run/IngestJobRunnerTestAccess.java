package com.ssafy.ssabangpalbang.batch.run;

import java.time.Duration;

/**
 * 다른 패키지의 통합 테스트(S15P31F104-164 {@code batch.integration})가 {@link IngestJobRunner}의 package-private 테스트
 * 훅을 쓰도록 연다. 테스트 소스 전용이며 동작은 바꾸지 않는다.
 */
public final class IngestJobRunnerTestAccess {

    private IngestJobRunnerTestAccess() {
    }

    /** 파이프라인 스레드가 아파트 Job 종료를 확인하는 간격(기본 2초)을 줄인다. */
    public static void setPipelinePollInterval(IngestJobRunner jobRunner, Duration interval) {
        jobRunner.setPipelinePollInterval(interval);
    }

    /** 파이프라인(두 Job 사이 대기 포함)이 진행 중이면 true. */
    public static boolean isPipelineActive(IngestJobRunner jobRunner) {
        return jobRunner.isPipelineActive();
    }
}
