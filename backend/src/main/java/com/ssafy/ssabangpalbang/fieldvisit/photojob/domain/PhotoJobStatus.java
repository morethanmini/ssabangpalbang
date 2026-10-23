package com.ssafy.ssabangpalbang.fieldvisit.photojob.domain;

/**
 * photo_job.status 값이다.
 *
 * <p>PENDING → PROCESSING → COMPLETED | REVIEW_REQUIRED | FAILED.
 * REVIEW_REQUIRED는 사용자 선택(그대로 사용 → COMPLETED, 재촬영 → CANCELED)을
 * 기다린다. 사용자는 진행 중이거나 검토가 필요한 작업을 CANCELED로 바꿀 수 있다.</p>
 */
public enum PhotoJobStatus {
    PENDING,
    PROCESSING,
    REVIEW_REQUIRED,
    COMPLETED,
    FAILED,
    CANCELED
}
