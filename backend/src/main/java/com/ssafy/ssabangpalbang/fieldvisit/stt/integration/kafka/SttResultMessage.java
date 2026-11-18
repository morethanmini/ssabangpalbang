package com.ssafy.ssabangpalbang.fieldvisit.stt.integration.kafka;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param segments DONE에만 올 수 있는 받아쓰기 구간(AI-007). 없으면 null
 */
public record SttResultMessage(
        Integer schemaVersion,
        String sttId,
        Integer attemptNo,
        SttResultStatus status,
        OffsetDateTime startedAt,
        String textContent,
        OffsetDateTime completedAt,
        String failCode,
        String failReason,
        Boolean retryable,
        OffsetDateTime failedAt,
        List<Segment> segments
) {

    public record Segment(Integer startMs, Integer endMs, String text) {
    }
}
