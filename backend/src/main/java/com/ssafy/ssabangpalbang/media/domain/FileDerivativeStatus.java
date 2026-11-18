package com.ssafy.ssabangpalbang.media.domain;

/**
 * file_derivative.status 값이다.
 *
 * <p>PENDING → READY | REVIEW_REQUIRED | FAILED,
 * REVIEW_REQUIRED → READY | FAILED. 공개 경로에는 READY만 사용한다.</p>
 */
public enum FileDerivativeStatus {
    PENDING,
    READY,
    REVIEW_REQUIRED,
    FAILED
}
