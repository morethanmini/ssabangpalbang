package com.ssafy.ssabangpalbang.fieldvisit.photojob.domain;

/**
 * photo_job.stage 값이다. 품질 점검(AI-003)은 현장 기록에, 분석 단계(AI-004 관찰·AI-005 항목 추천)는 사진 초안에 연결한다.
 */
public enum PhotoJobStage {
    QUALITY_CHECK,
    OBSERVATION,
    ITEM_SUGGESTION;

    /** BE-076 사진 초안 분석 단계인지. Kafka 메시지 schemaVersion 2를 쓴다. */
    public boolean isDraftAnalysis() {
        return this != QUALITY_CHECK;
    }
}
