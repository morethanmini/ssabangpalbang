package com.ssafy.ssabangpalbang.fieldvisit.stt.service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param segments 받아쓰기 구간(AI-007). AI가 보내지 않으면 빈 목록이다
 */
public record SttSuccessResult(
        String sttId,
        int attemptNo,
        String textContent,
        OffsetDateTime completedAt,
        List<SttTranscriptSegment> segments
) {

    public SttSuccessResult {
        segments = segments == null ? List.of() : List.copyOf(segments);
    }

    public SttSuccessResult(
            String sttId,
            int attemptNo,
            String textContent,
            OffsetDateTime completedAt
    ) {
        this(sttId, attemptNo, textContent, completedAt, List.of());
    }
}
