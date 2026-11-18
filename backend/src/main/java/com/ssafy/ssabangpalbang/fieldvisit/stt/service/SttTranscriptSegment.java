package com.ssafy.ssabangpalbang.fieldvisit.stt.service;

/**
 * 받아쓰기 구간(AI-007). 시각은 녹음 시작 기준 밀리초다.
 */
public record SttTranscriptSegment(
        int startMs,
        int endMs,
        String text
) {
}
