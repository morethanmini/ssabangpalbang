package com.ssafy.ssabangpalbang.fieldvisit.photojob.domain;

/**
 * 캡션 단계(AI-004)가 사진을 설명하는 방식이다.
 * UNCERTAIN_ONLY이면 확정 표현 없이 추정·판독 불가로만 설명한다.
 */
public enum PhotoCaptionPolicy {
    NORMAL,
    UNCERTAIN_ONLY
}
